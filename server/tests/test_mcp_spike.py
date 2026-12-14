import asyncio

from mcp.shared.memory import create_connected_server_and_client_session

from app.mcp import AuraMCP

MCP_HEADERS = {
    "Accept": "application/json, text/event-stream",
    "Content-Type": "application/json",
}


def test_ping_in_memory_client():
    """El cliente MCP en memoria llama a la herramienta `ping`."""

    async def run() -> str:
        mcp = AuraMCP()
        async with create_connected_server_and_client_session(mcp.server._mcp_server) as client:
            await client.initialize()
            result = await client.call_tool("ping", {})
            return result.content[0].text

    assert asyncio.run(run()) == "pong"


def test_ping_listed_as_tool():
    async def run() -> list[str]:
        mcp = AuraMCP()
        async with create_connected_server_and_client_session(mcp.server._mcp_server) as client:
            await client.initialize()
            tools = await client.list_tools()
            return [t.name for t in tools.tools]

    assert "ping" in asyncio.run(run())


def test_ping_over_http_mcp_endpoint(client):
    """`/mcp` responde por Streamable HTTP y `ping` devuelve 'pong'."""
    init = client.post(
        "/mcp/",
        headers=MCP_HEADERS,
        json={
            "jsonrpc": "2.0",
            "id": 1,
            "method": "initialize",
            "params": {
                "protocolVersion": "2025-06-18",
                "capabilities": {},
                "clientInfo": {"name": "test", "version": "0"},
            },
        },
    )
    assert init.status_code == 200, init.text

    call = client.post(
        "/mcp/",
        headers=MCP_HEADERS,
        json={
            "jsonrpc": "2.0",
            "id": 2,
            "method": "tools/call",
            "params": {"name": "ping", "arguments": {}},
        },
    )
    assert call.status_code == 200, call.text
    body = call.json()
    assert body["result"]["content"][0]["text"] == "pong"
