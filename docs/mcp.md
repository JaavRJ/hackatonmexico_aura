# MCP en el servidor AURA (spike PAY-039)

El servidor FastAPI expone un servidor MCP (Model Context Protocol) por **Streamable HTTP** en `/mcp`.

- SDK: `mcp==1.30.0` (`server/requirements.txt`), usando `mcp.server.fastmcp.FastMCP`.
- Código: `server/app/mcp/__init__.py` (clase `AuraMCP`), montado en `server/app/main.py`.
- Modo `stateless_http` + `json_response`: cada petición es independiente, sin sesión que mantener.
- Herramienta de prueba: `ping` → responde `"pong"`.

## Herramientas de AURA Negocios (PAY-041)

| Herramienta | Argumentos | Devuelve |
|---|---|---|
| `listar_negocios` | — | `{negocios: [{id, nombre}]}` |
| `buscar_productos` | `texto`, `negocio?` | `{productos: [{id, nombre, precio, negocio}]}` |
| `crear_pedido` | `negocio`, `items: [{id, cantidad 1–20}]` (máx. 20) | `{saleId, idc, qrString, total, items, expira}` |
| `estado_pedido` | `saleId` | `{saleId, estado, monto}` |

**No hay herramienta para pagar.** `crear_pedido` no acepta precios ni montos: el total sale del catálogo del
servidor. El `qrString` lo paga la app, después del "sí" de la persona.

Como `POST /api/tienda/checkout`, `crear_pedido` es público y crea un cobro CoDi real en pey (vence en 6 min); a diferencia de él, desde fuera pide token;
no mueve dinero mientras nadie lo pague.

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
4. Antes, definir `MCP_TOKEN` en Render. Conectar MCP Inspector a `https://<servicio>.onrender.com/mcp/` con Streamable HTTP y el header `Authorization: Bearer <MCP_TOKEN>` (el `curl` del paso 3 lleva el mismo header).

Estado: **no verificado en Render**. Lo probado es el test local con el cliente de pruebas.

### Plan B (si no monta en Render en 30 min)

Exponer las mismas funciones como herramientas normales del LLM (sin protocolo MCP). En el pitch no se dice "MCP".

## Notas de seguridad del spike

- **Host:** solo se aceptan `localhost`, `127.0.0.1`, `testserver`, el dominio de Render (`RENDER_EXTERNAL_HOSTNAME`, lo pone Render) y los de `MCP_ALLOWED_HOSTS` (separados por coma).
- **Token:** con la variable `MCP_TOKEN` definida, todas las peticiones necesitan `Authorization: Bearer <MCP_TOKEN>`. Sin ella, `/mcp` solo abre a esta misma máquina y sin proxy (una petición con `X-Forwarded-For` o `Forwarded` recibe 401). En Render la pone el humano en *Environment*; nunca va al repo.
- La herramienta con efecto es `crear_pedido` (crea un cobro, no paga).
- Cada lifespan reconstruye el `FastMCP` (`AuraMCP.lifespan`): el session manager del SDK solo puede correr una vez por instancia, y los tests reutilizan la app.
