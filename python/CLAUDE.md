# Python

## Build and test

```bash
cd python && uv sync --all-packages && uv run pytest -v && uv run ruff check . && uv run ruff format --check .
```

CI: `ci-python.yaml`.

## Proto sync

Stubs are committed under `python/sdk/src/t0_usdt_pay_sdk/api/`. A new proto file
in the sync means a new import in `python/sdk/src/t0_usdt_pay_sdk/registry.py`.

`tzero/v1/common/timeout.proto` has no stub here: the stubs and `registry.py` import
t0-provider-sdk's copy as `tzero.v1.common.timeout_pb2`. A copy of our own differs
from provider-sdk's in its file options, and the two in one process fail with
"duplicate file name". `buf generate --clean` still writes
`api/tzero/v1/common/timeout_pb2.py(i)` (the remote plugins ignore `exclude_paths`),
so delete both files after it, as `generate-clients.yaml` does. The import-order
tests in `sdk/tests/test_deadline.py` fail if the file comes back.

`generate-clients.yaml` runs `buf generate --clean` in `python/sdk`.

## Provider SDK

`t0-provider-sdk==1.4.2` is pinned exact in `python/sdk/pyproject.toml`. Bump
deliberately, not as drive-by. `buf.validate` descriptors are owned by
provider-sdk's `api/buf/` package — this SDK ships no `buf/` directory.

`protoc-gen-connectrpc` is pinned exact in `python/pyproject.toml`: the stubs in the
wheel are generated with it, and it must match the `connectrpc` floor in
`python/sdk/pyproject.toml`. Move both together and regenerate.
