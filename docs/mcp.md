# MCP en el servidor AURA (spike PAY-039)

El servidor FastAPI expone un servidor MCP (Model Context Protocol) por **Streamable HTTP** en `/mcp`.

- SDK: `mcp==1.30.0` (`server/requirements.txt`), usando `mcp.server.fastmcp.FastMCP`.
- Código: `server/app/mcp/__init__.py` (clase `AuraMCP`), montado en `server/app/main.py`.
- Modo `stateless_http` + `json_response`: cada petición es independiente, sin sesión que mantener.
- Herramienta de prueba: `ping` → responde `"pong"`.

## Probar en local

```powershell
cd server
python -m venv .venv
.\.venv\Scripts\python -m pip install -r requirements.txt
.\.venv\Scripts\python -m uvicorn app.main:app --port 8000
```

Con el servidor corriendo, el endpoint es `http://localhost:8000/mcp/` (con la barra final).

## Conectar con MCP Inspector

1. En otra terminal: `npx @modelcontextprotocol/inspector`
2. En la UI del Inspector: **Transport Type** = `Streamable HTTP`, **URL** = `http://localhost:8000/mcp/`.
3. Pulsar **Connect**, abrir **Tools**, elegir `ping` y ejecutar. Debe devolver `pong`.

## Probar con curl (sin Inspector)

```bash
curl -s http://localhost:8000/mcp/ \
  -H "Accept: application/json, text/event-stream" \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"ping","arguments":{}}}'
```

Respuesta esperada: `"result"` con `content[0].text == "pong"`.

## Tests

```powershell
cd server
.\.venv\Scripts\python -m pytest -q tests/test_mcp_spike.py
```

Cubren: `ping` con el cliente MCP en memoria, `ping` listado como herramienta, y `ping` por HTTP en `/mcp/`.

## Despliegue en Render (pendiente, lo hace el humano)

El agente no despliega. Para comprobar `/mcp` en Render:

1. Hacer merge del PR de PAY-039 a `main`.
2. En Render, redeplegar el servicio del backend (el mismo que sirve `/health`).
3. Comprobar: `curl -s https://<servicio>.onrender.com/mcp/ -H "Accept: application/json, text/event-stream" -H "Content-Type: application/json" -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"ping","arguments":{}}}'`
4. Conectar MCP Inspector a `https://<servicio>.onrender.com/mcp/` con Streamable HTTP.

Estado: **no verificado en Render**. Lo probado es el test local con el cliente de pruebas.

### Plan B (si no monta en Render en 30 min)

Exponer las mismas funciones como herramientas normales del LLM (sin protocolo MCP). En el pitch no se dice "MCP".

## Notas de seguridad del spike

- `enable_dns_rebinding_protection=False`: el servidor acepta cualquier header `Host`. Para el spike es necesario porque Render y los clientes de prueba no usan localhost. Antes de producción hay que fijar `allowed_hosts` en `TransportSecuritySettings`.
- La única herramienta es `ping`, sin efectos. Las herramientas reales (PAY-041) necesitan revisión de seguridad antes de exponerse.
- Cada lifespan reconstruye el `FastMCP` (`AuraMCP.lifespan`): el session manager del SDK solo puede correr una vez por instancia, y los tests reutilizan la app.
