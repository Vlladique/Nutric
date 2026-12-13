"""Check the real local HTTP contract with a simulated OpenAI response."""

import base64
import importlib.util
import json
import os
from pathlib import Path
from threading import Thread
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from unittest.mock import patch

server_file = Path(__file__).resolve().parents[1] / "server" / "server.py"
spec = importlib.util.spec_from_file_location("nutric_server", server_file)
service = importlib.util.module_from_spec(spec)
spec.loader.exec_module(service)

# A small marker-wrapped payload is sufficient for the mocked provider contract.
jpeg = bytes.fromhex("ffd8ff00ffd9")
seen = []

def upstream(request, *, timeout):
    from io import BytesIO
    assert request.method == "POST"
    body = json.loads(request.data)
    content = body["input"][0]["content"]
    assert content[1]["image_url"] == "data:image/jpeg;base64," + base64.b64encode(jpeg).decode()
    assert body["text"]["format"]["strict"] is True
    assert body["store"] is False
    seen.append(True)
    response = {"status":"completed","output":[{"type":"message","content":[{
        "type":"output_text","text":json.dumps({"foods":["рис","курица","рис"]},ensure_ascii=False)
    }]}]}
    return BytesIO(json.dumps(response).encode())

def call(base, body=jpeg, kind="image/jpeg"):
    try:
        req = Request(base+"/recognize", data=body, headers={"Content-Type":kind})
        with urlopen(req, timeout=5) as response:
            return response.status, json.load(response)
    except HTTPError as error:
        return error.code, json.load(error)

with service.ThreadingHTTPServer(("127.0.0.1",0), service.Handler) as httpd:
    thread = Thread(target=httpd.serve_forever)
    thread.start()
    try:
        base = f"http://127.0.0.1:{httpd.server_port}"
        with patch.dict(os.environ, {"OPENAI_API_KEY":"test-key"}), patch.object(service,"urlopen",upstream):
            assert call(base) == (200, {"foods":["рис","курица"]})
            assert call(base, kind="text/plain")[0] == 415
            assert call(base, body=b"invalid-format")[0] == 400
            assert len(seen)==1
        with patch.dict(os.environ, {"OPENAI_API_KEY":""}):
            assert call(base)[0] == 503
    finally:
        httpd.shutdown()
        thread.join()
print("JPEG → локальный HTTP → контракт ответа → JSON, ошибки 400/415/503 — пройдено")
