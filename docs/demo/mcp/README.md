# Demo del MCP desde un cliente externo (PAY-044)

**Estado: capturas pendientes.** No hay clip ni imagen todavía: el MCP no se ha probado en Render (ver `docs/mcp.md`, "no verificado en Render"). Esta guía es para grabarlas.

Mensaje para el pitch: "cualquier asistente puede comprar en las tiendas de AURA Negocio". El asistente **crea el pedido, no paga**: el `qrString` lo paga la app tras el "sí" de la persona.

## Antes
1. Render con el último `main` desplegado y `MCP_TOKEN` definido (lo hace el humano).
2. Datos sembrados: `python scripts/seed_demo.py` (el estado vive en memoria; ver `docs/demo/seed.md`).
3. `npx @modelcontextprotocol/inspector`. Transport `Streamable HTTP`, URL `https://<servicio>.onrender.com/mcp/`, header `Authorization: Bearer <MCP_TOKEN>`. No mostrar el token en pantalla.

## Qué grabar (≈ 40 s)
| # | Herramienta | Argumentos | Se ve |
|---|---|---|---|
| 1 | `listar_negocios` | — | `don-pepe` en la lista |
| 2 | `buscar_productos` | `texto: "tortillas"`, `negocio: "don-pepe"` | producto con precio |
| 3 | `crear_pedido` | `negocio: "don-pepe"`, `items: [{id: <del paso 2>, cantidad: 1}]` | `saleId`, `total`, `qrString`, `expira` |
| 4 | `estado_pedido` | `saleId` | `ABIERTO` (o `PAGADO` si ya se pagó con la app) |

Cuidado: `crear_pedido` crea un cobro CoDi **real** en pey y vence en 6 min. No hace falta pagarlo para el clip.

## Guardar en esta carpeta
`01-listar.png`, `02-buscar.png`, `03-pedido.png`, `04-estado.png` (o `mcp.mp4`). Sin token ni `qrString` completo a la vista.

## Plan B
Si Render no responde: Inspector contra `http://localhost:8000/mcp/` (`docs/mcp.md`, "Probar en local") y decir que es local.
