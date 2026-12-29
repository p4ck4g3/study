"""A minimal ASGI app: one WebSocket route that answers each message with its size."""


async def app(scope, receive, send):
    if scope["type"] != "websocket":
        return
    await receive()
    await send({"type": "websocket.accept"})
    while (event := await receive())["type"] == "websocket.receive":
        size = len(event.get("bytes") or event.get("text") or "")
        await send({"type": "websocket.send", "text": f"got {size} bytes"})
