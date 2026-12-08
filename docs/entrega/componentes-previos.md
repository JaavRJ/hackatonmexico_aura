# Componentes previos y licencias de terceros

## Componente previo: AURA
- **AURA** es un asistente de accesibilidad para Android que existe desde **septiembre de 2026**, antes del inicio del evento (14 de noviembre de 2026).
- Su historial se importó completo al repositorio (commit "importar AURA (componente previo, desde sep 2026) con su historial"; primer commit del proyecto AURA: `6b7a84f`, "inicializar proyecto AURA - Etapa 0").
- Incluye: servicio de accesibilidad, overlay, motor de agente (AuraEngine), modo Simple, modo Banco (suspensión automática en apps bancarias), integración con modelo local (Gemma vía LiteRT-LM) y spikes de gestos. Está en `app/`, `spike-gemma/`, `spike-gestos/`, `docs/PLAN_MODOS_AURA.md` y `READMEaura.md`.

## Trabajo nuevo del evento (desde el 14 de nov de 2026)
Todo lo de pagos: backend `server/` (FastAPI, cliente de pey, FakePey, máquina de estados de pagos, círculo de respaldo, caja, reglas, verificación de contacto), módulo de pagos de Android, panel web, seed de demo y estos documentos. Se declara así por las reglas del evento (sección 10).

## Licencia del proyecto
MIT (`LICENSE`, derechos de Javier Reyna).

## Dependencias del backend (`server/requirements.txt`)
Licencias leídas del metadato de los paquetes instalados.

| Paquete | Versión | Licencia |
|---|---|---|
| fastapi | 0.165.1 | MIT |
| uvicorn | 0.55.0 | BSD-3-Clause |
| httpx | 0.29.0 | BSD-3-Clause |
| sqlmodel | 0.0.50 | MIT |
| pydantic-settings | 2.16.4 | MIT |
| standardwebhooks | 1.4.2 | MIT |
| qrcode | 8.2 | BSD |
| pillow | 13.0.0 | MIT-CMU |
| pytest (pruebas) | 9.2.0 | MIT |
| respx (pruebas) | 0.23.1 | BSD-3-Clause |

## Dependencias de Android (`gradle/libs.versions.toml`)
Licencias no confirmadas desde el repositorio; revisar antes de publicar.

| Biblioteca | Versión | Licencia |
|---|---|---|
| AndroidX (core-ktx, lifecycle, activity-compose, Compose BOM, Material 3, CameraX) | ver archivo | [verificar licencia] |
| kotlinx-coroutines, kotlinx-serialization | 1.11.0 / 1.7.3 | [verificar licencia] |
| OkHttp | 4.12.0 | [verificar licencia] |
| Timber | 5.0.1 | [verificar licencia] |
| LiteRT-LM (litertlm-android) | 0.19.1 | [verificar licencia] |
| MediaPipe tasks-vision | 0.10.26.1 | [verificar licencia] |
| Google Play Services code scanner | 16.1.0 | [verificar licencia] |
| JUnit 5, MockK, org.json, MockWebServer (pruebas) | ver archivo | [verificar licencia] |

## Modelos y servicios
- Modelo de lenguaje Gemma (local, vía LiteRT-LM): [verificar licencia y términos de uso del modelo].
- API de pey (`api.pey.mx`): servicio de terceros, usado con la cuenta del equipo.
- Render (despliegue del backend): servicio de terceros.

## Uso de IA
Las reglas del evento permiten usar IA sin declararla; se menciona por transparencia: el equipo usó agentes de código durante el desarrollo.
