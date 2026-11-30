"""Each call's deadline comes from its method's timeout option in the proto
(tzero.v1.common.timeout): CreatePaymentIntent 10 s, GetPaymentQuote 30 s. A call's
own timeout_ms replaces it."""

from __future__ import annotations

import subprocess
import sys
import threading
from collections.abc import Iterator
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest
from t0_usdt_pay_sdk import ConnectError, create_client, create_client_sync
from t0_usdt_pay_sdk.api.tzero.v1.pay.acquirer import acquirer_pb2
from t0_usdt_pay_sdk.api.tzero.v1.pay.acquirer.acquirer_connect import (
    AcquirerServiceClient,
    AcquirerServiceClientSync,
)

PRIVATE_KEY = "0x" + "11" * 32

_GRPC_UNITS = {"H": 3_600_000, "M": 60_000, "S": 1000, "m": 1, "u": 1e-3, "n": 1e-6}


def _timeout_ms(headers: dict[str, str]) -> float:
    if "connect-timeout-ms" in headers:
        return float(headers["connect-timeout-ms"])
    value = headers["grpc-timeout"]
    return float(value[:-1]) * _GRPC_UNITS[value[-1]]


class _Recorder(BaseHTTPRequestHandler):
    timeouts: list[float] = []

    def do_POST(self) -> None:
        self.rfile.read(int(self.headers.get("content-length", "0")))
        _Recorder.timeouts.append(_timeout_ms({k.lower(): v for k, v in self.headers.items()}))
        self.send_response(501)
        self.send_header("content-length", "0")
        self.end_headers()

    def log_message(self, *args: object) -> None:
        pass


@pytest.fixture(scope="module")
def base_url() -> Iterator[str]:
    server = ThreadingHTTPServer(("127.0.0.1", 0), _Recorder)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    yield f"http://127.0.0.1:{server.server_address[1]}"
    server.shutdown()


def _sent_timeout_ms(call: object) -> float:
    before = len(_Recorder.timeouts)
    with pytest.raises(ConnectError):
        call()  # type: ignore[operator]
    assert len(_Recorder.timeouts) == before + 1, "the call did not reach the server"
    return _Recorder.timeouts[before]


def test_sync_create_payment_intent_gets_10_s(base_url: str) -> None:
    t0 = create_client_sync(PRIVATE_KEY, AcquirerServiceClientSync, base_url=base_url)
    ms = _sent_timeout_ms(lambda: t0.create_payment_intent(acquirer_pb2.CreatePaymentIntentRequest()))
    assert 9_000 < ms <= 10_000


def test_sync_get_payment_quote_gets_30_s(base_url: str) -> None:
    t0 = create_client_sync(PRIVATE_KEY, AcquirerServiceClientSync, base_url=base_url)
    ms = _sent_timeout_ms(lambda: t0.get_payment_quote(acquirer_pb2.GetPaymentQuoteRequest()))
    assert 29_000 < ms <= 30_000


def test_sync_call_timeout_wins(base_url: str) -> None:
    t0 = create_client_sync(PRIVATE_KEY, AcquirerServiceClientSync, base_url=base_url)
    ms = _sent_timeout_ms(lambda: t0.get_payment_quote(acquirer_pb2.GetPaymentQuoteRequest(), timeout_ms=2_000))
    assert 1_000 < ms <= 2_000


async def _async_sent_timeout_ms(call: object) -> float:
    before = len(_Recorder.timeouts)
    with pytest.raises(ConnectError):
        await call()  # type: ignore[operator]
    assert len(_Recorder.timeouts) == before + 1, "the call did not reach the server"
    return _Recorder.timeouts[before]


async def test_async_create_payment_intent_gets_10_s(base_url: str) -> None:
    t0 = create_client(PRIVATE_KEY, AcquirerServiceClient, base_url=base_url)
    ms = await _async_sent_timeout_ms(lambda: t0.create_payment_intent(acquirer_pb2.CreatePaymentIntentRequest()))
    assert 9_000 < ms <= 10_000


async def test_async_get_payment_quote_gets_30_s(base_url: str) -> None:
    t0 = create_client(PRIVATE_KEY, AcquirerServiceClient, base_url=base_url)
    ms = await _async_sent_timeout_ms(lambda: t0.get_payment_quote(acquirer_pb2.GetPaymentQuoteRequest()))
    assert 29_000 < ms <= 30_000


async def test_async_call_timeout_wins(base_url: str) -> None:
    t0 = create_client(PRIVATE_KEY, AcquirerServiceClient, base_url=base_url)
    ms = await _async_sent_timeout_ms(
        lambda: t0.get_payment_quote(acquirer_pb2.GetPaymentQuoteRequest(), timeout_ms=2_000)
    )
    assert 1_000 < ms <= 2_000


# timeout.proto has one copy, provider-sdk's: the generated stubs import it as
# tzero.v1.common.timeout_pb2. These run in a fresh interpreter, because the
# import order decides which modules load first.
_CALL = """
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from t0_usdt_pay_sdk import ConnectError, create_client_sync
from t0_usdt_pay_sdk.api.tzero.v1.pay.acquirer import acquirer_pb2
from t0_usdt_pay_sdk.api.tzero.v1.pay.acquirer.acquirer_connect import AcquirerServiceClientSync

seen = []

class H(BaseHTTPRequestHandler):
    def do_POST(self):
        self.rfile.read(int(self.headers.get("content-length", "0")))
        seen.append(self.headers.get("connect-timeout-ms") or self.headers.get("grpc-timeout"))
        self.send_response(501)
        self.send_header("content-length", "0")
        self.end_headers()

    def log_message(self, *args):
        pass

server = ThreadingHTTPServer(("127.0.0.1", 0), H)
threading.Thread(target=server.serve_forever, daemon=True).start()
t0 = create_client_sync("0x" + "11" * 32, AcquirerServiceClientSync,
                        base_url=f"http://127.0.0.1:{server.server_address[1]}")
try:
    t0.create_payment_intent(acquirer_pb2.CreatePaymentIntentRequest())
except ConnectError:
    pass
print(seen[0])
"""


def _run(prelude: str) -> str:
    result = subprocess.run([sys.executable, "-c", prelude + _CALL], capture_output=True, text=True)
    assert result.returncode == 0, f"stdout={result.stdout}\nstderr={result.stderr}"
    return result.stdout.strip()


def _assert_10_s(sent: str) -> None:
    ms = float(sent) if sent.isdigit() else float(sent[:-1]) * _GRPC_UNITS[sent[-1]]
    assert 9_000 < ms <= 10_000, sent


def test_import_order_usdt_pay_sdk_first() -> None:
    _assert_10_s(_run("import t0_usdt_pay_sdk\nimport t0_provider_sdk.api.tzero.v1.common.timeout_pb2\n"))


def test_import_order_provider_sdk_first() -> None:
    _assert_10_s(
        _run(
            "import t0_provider_sdk\n"
            "import t0_provider_sdk.api.tzero.v1.common.timeout_pb2\n"
            "import t0_provider_sdk.network\n"
            "import t0_usdt_pay_sdk\n"
        )
    )
