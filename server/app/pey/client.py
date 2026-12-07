"""HttpPey: cliente real de api.pey.mx (Bearer). Siempre manda numRef y expiration ≥ 360."""
from typing import Optional

import httpx

from app.config import get_settings
from app.pey.base import PeyClient, PeyError
from app.schemas.pey import (
    MIN_EXPIRATION,
    PaymentLinkCreateRequest,
    PaymentLinkCreateResponse,
    PushCreateRequest,
    PushCreateResponse,
    QrCreateRequest,
    QrCreateResponse,
    TransactionResponse,
)


class HttpPey(PeyClient):
    def __init__(self, api_key: Optional[str] = None, base_url: Optional[str] = None,
                 http: Optional[httpx.Client] = None, timeout: float = 15.0):
        s = get_settings()
        self._key = api_key if api_key is not None else s.PEY_API_KEY
        self._http = http or httpx.Client(base_url=base_url or s.PEY_BASE_URL, timeout=timeout)

    def _request(self, method: str, path: str, body: Optional[dict] = None) -> dict:
        try:
            r = self._http.request(method, path, json=body, headers={"Authorization": f"Bearer {self._key}"})
        except httpx.HTTPError as e:
            raise PeyError(0, "network_error", str(e)) from e
        if r.status_code >= 400:
            try:
                err = r.json().get("error", {})
            except ValueError:
                err = {}
            raise PeyError(r.status_code, err.get("type", "http_error"), err.get("message", r.text[:200]),
                           err.get("requestId"))
        return r.json()

    @staticmethod
    def _dump(req) -> dict:
        d = req.model_dump(exclude_none=True)
        d["numRef"] = d.get("numRef") or "0"
        if "expiration" in d and d["expiration"] != 0:
            d["expiration"] = max(d["expiration"], MIN_EXPIRATION)
        return d

    def create_qr(self, req: QrCreateRequest) -> QrCreateResponse:
        return QrCreateResponse.model_validate(self._request("POST", "/codi/qr", self._dump(req)))

    def create_push(self, req: PushCreateRequest) -> PushCreateResponse:
        return PushCreateResponse.model_validate(self._request("POST", "/codi/pn", self._dump(req)))

    def create_payment_link(self, req: PaymentLinkCreateRequest) -> PaymentLinkCreateResponse:
        return PaymentLinkCreateResponse.model_validate(
            self._request("POST", "/payment-link/create", req.model_dump(exclude_none=True)))

    def get_transaction(self, transaction_id: str) -> TransactionResponse:
        return TransactionResponse.model_validate(self._request("GET", f"/transaction/{transaction_id}"))
