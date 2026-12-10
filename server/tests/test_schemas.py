import json
from pathlib import Path

import pytest
from pydantic import ValidationError
from standardwebhooks.webhooks import Webhook, WebhookVerificationError

from app.pey import FakePey, PeyClient
from app.schemas import api, models
from app.schemas.pey import (
    CodiPnPaymentReceived,
    CodiQrPaymentReceived,
    PaymentLinkStatusUpdated,
    PushCreateRequest,
    PushCreateResponse,
    QrCreateRequest,
    QrCreateResponse,
    PaymentLinkCreateRequest,
    idc_from_qr_string,
    parse_webhook,
)

FIX = Path(__file__).parent / "fixtures"


def load(rel: str) -> dict:
    return json.loads((FIX / rel).read_text(encoding="utf-8"))


# --- Estados ---
def test_estado_pago_values():
    assert [e.value for e in models.EstadoPago] == [
        "SOLICITADO", "ENVIADO_AL_RESPALDO", "PAGADO", "VENCIDO", "RECHAZADO_POR_REGLA", "POR_CONCILIAR",
    ]


def test_entities_build():
    pago = models.Pago(id="p1", quienPide="sofi", quienPaga="laura", monto=45, transactionId="tx")
    assert pago.estado is models.EstadoPago.SOLICITADO
    assert pago.model_dump(by_alias=True)["transactionId"] == "tx"
    for cls, kw in [
        (models.Persona, dict(id="1", nombre="Laura", celular="5512345678")),
        (models.Vinculo, dict(id="v", usuario="1", respaldo="2")),
        (models.Regla, dict(vinculo="v", limiteDiario=100)),
        (models.Cobro, dict(saleId="s", comercio="c", monto=45)),
        (models.EventoWebhook, dict(webhookId="w", tipo="codi.pn.payment_received", payload={})),
    ]:
        assert cls(**kw)


def test_comercio_secrets_not_leaked():
    c = models.Comercio(id="c", nombre="Don Pepe", peyApiKey="sk_live_x", peyWebhookSecret="whsec_x")
    assert "sk_live_x" not in repr(c) and "sk_live_x" not in c.model_dump_json()
    public = models.ComercioPublico.model_validate(c.model_dump())
    assert "peyApiKey" not in public.model_dump(by_alias=True)


# --- pey: fixtures ---
@pytest.mark.parametrize("name,model", [
    ("webhook_codi_qr_payment_received.json", CodiQrPaymentReceived),
    ("webhook_codi_pn_payment_received.json", CodiPnPaymentReceived),
    ("webhook_payment_link_status_updated.json", PaymentLinkStatusUpdated),
])
def test_webhook_fixtures_parse(name, model):
    event = parse_webhook(load(f"pey/{name}"))
    assert isinstance(event, model)
    assert all(isinstance(v, str) for v in event.metadata.values()) if hasattr(event, "metadata") else True


def test_pn_webhook_has_no_codi_id():
    assert "codiId" not in load("pey/webhook_codi_pn_payment_received.json")


def test_unknown_webhook_type():
    with pytest.raises(ValueError):
        parse_webhook({"type": "otro"})


def test_create_responses_parse():
    qr = QrCreateResponse.model_validate(load("pey/codi_qr_create_response.json"))
    assert idc_from_qr_string(qr.qrString) == qr.id
    assert PushCreateResponse.model_validate(load("pey/codi_pn_create_response.json")).codiId


@pytest.mark.parametrize("bad", ["", "hola", "[1,2]", "{\"TYP\":1}", None, "https://otro.banco/qr"])
def test_idc_from_foreign_qr_is_none(bad):
    assert idc_from_qr_string(bad) is None


def test_pey_request_validation():
    assert QrCreateRequest(amount=1, expiration=0).expiration == 0
    with pytest.raises(ValidationError):
        QrCreateRequest(amount=1, expiration=100)
    with pytest.raises(ValidationError):
        QrCreateRequest(amount=1, concept="x" * 41)
    with pytest.raises(ValidationError):
        QrCreateRequest(amount=1, numRef="12345678")
    with pytest.raises(ValidationError):
        PushCreateRequest(amount=1, phoneNumber="123")
    with pytest.raises(ValidationError):
        PushCreateRequest(amount=1, phoneNumber="5512345678", expiration=300)
    with pytest.raises(ValidationError):
        PushCreateRequest(amount=1_000_001, phoneNumber="5512345678")


# --- API: ejemplos compartidos con Android ---
API_EXAMPLES = {
    "circle_invite_request.json": api.CircleInviteRequest,
    "circle_invite_response.json": api.CircleInviteResponse,
    "circle_list_response.json": api.CircleListResponse,
    "caja_cobro_request.json": api.CajaCobroRequest,
    "caja_cobro_response.json": api.CajaCobroResponse,
    "caja_cobro_estado.json": api.CajaCobroEstado,
    "scan_request.json": api.ScanRequest,
    "scan_response_enviado.json": api.ScanResponse,
    "scan_response_necesita_permiso.json": api.ScanResponse,
    "scan_response_desconocido.json": api.ScanResponse,
    "pago_estado_response.json": api.PagoEstadoResponse,
    "regla_request.json": api.ReglaRequest,
    "regla_response.json": api.ReglaResponse,
    "charge_request.json": api.ChargeRequest,
    "charge_response.json": api.ChargeResponse,
    "verify_request.json": api.VerifyRequest,
    "verify_response.json": api.VerifyResponse,
}


def test_every_api_example_is_covered():
    assert {p.name for p in (FIX / "api").glob("*.json")} == set(API_EXAMPLES)


@pytest.mark.parametrize("name", sorted(API_EXAMPLES))
def test_api_examples_roundtrip(name):
    data = load(f"api/{name}")
    obj = API_EXAMPLES[name].model_validate(data)
    assert set(obj.model_dump(by_alias=True, mode="json")) == set(data)


def test_scan_outcomes():
    assert api.ScanResponse.model_validate(load("api/scan_response_desconocido.json")).conocido is False
    perm = api.ScanResponse.model_validate(load("api/scan_response_necesita_permiso.json"))
    assert perm.resultado is api.ResultadoScan.NECESITA_PERMISO and perm.motivo


# --- FakePey ---
def test_fakepey_is_a_pey_client():
    assert isinstance(FakePey(), PeyClient)


def test_fakepey_webhooks_match_fixture_keys():
    fake = FakePey()
    push = fake.create_push(PushCreateRequest(amount=45, phoneNumber="5512345678", numRef="1",
                                              metadata={"saleId": "s1", "requester": "sofi"}))
    assert isinstance(push, PushCreateResponse)
    qr = fake.create_qr(QrCreateRequest(amount=45, numRef="1", metadata={"saleId": "s1"}))
    assert idc_from_qr_string(qr.qrString) == qr.id
    link = fake.create_payment_link(PaymentLinkCreateRequest(amount=1500, clientReferenceId="bici"))

    pairs = [
        (fake.pay_push(push.transactionId), "webhook_codi_pn_payment_received.json"),
        (fake.pay_qr(qr.id), "webhook_codi_qr_payment_received.json"),
        (fake.pay_link(link.id), "webhook_payment_link_status_updated.json"),
    ]
    for signed, fixture in pairs:
        assert set(signed.payload) == set(load(f"pey/{fixture}")), fixture
        parse_webhook(signed.payload)
    assert fake.get_transaction(push.transactionId).status == "PAID"


def test_fakepey_qr_paid_twice_gives_two_transactions():
    fake = FakePey()
    qr = fake.create_qr(QrCreateRequest(amount=10, numRef="1"))
    a, b = fake.pay_qr(qr.id), fake.pay_qr(qr.id)
    assert a.payload["transactionId"] != b.payload["transactionId"]
    assert a.payload["codiQrId"] == qr.id


def test_fakepey_signature_roundtrip():
    fake = FakePey()
    push = fake.create_push(PushCreateRequest(amount=0.01, phoneNumber="5512345678", numRef="1"))
    signed = fake.pay_push(push.transactionId)
    assert set(signed.headers) == {"webhook-id", "webhook-timestamp", "webhook-signature"}
    assert Webhook(fake.webhook_secret).verify(signed.body, signed.headers)["transactionId"] == push.transactionId
    with pytest.raises(WebhookVerificationError):
        Webhook(fake.webhook_secret).verify(signed.body.replace("0.01", "9.99"), signed.headers)


# --- PAY-036: payloads reales de pey (2026-12-08; CLABE y trackingKey anonimizados) ---

def test_webhook_pn_real_con_metadata_anidada():
    ev = parse_webhook(load("pey/webhook_codi_pn_real_2026-12-08.json"))
    assert isinstance(ev, CodiPnPaymentReceived)
    assert ev.transactionId == "01M9BW1AJS4HE7H5X6055SFEXX"
    assert ev.bankAccountId is None
    assert ev.metadata["externalMetadata"]["pagoId"] == "ch_51ff90e18def"


def test_transaction_real_usa_id_y_metadata_anidada():
    from app.schemas.pey import TransactionResponse
    tx = TransactionResponse.model_validate(load("pey/transaction_paid_real_2026-12-08.json"))
    assert tx.transactionId == "01M9BPWNYMK4JY1DET7EFQAAXC"
    assert tx.status == "PAID"
