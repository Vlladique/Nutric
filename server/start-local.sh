#!/bin/bash
set -euo pipefail
server_dir="$(cd "$(dirname "$0")" && pwd)"
venv="${NUTRIC_VENV:-$server_dir/../.vision-venv}"
if [[ ! -x "$venv/bin/python" ]]; then
    python3 -m venv "$venv"
fi
if ! "$venv/bin/python" -c 'import numpy, onnxruntime, PIL' >/dev/null 2>&1; then
    "$venv/bin/python" -m pip install -r "$server_dir/requirements-local.txt"
fi
exec "$venv/bin/python" "$server_dir/server.py" --local-model "$server_dir/model/mobilenetv2-12.onnx" "$@"
