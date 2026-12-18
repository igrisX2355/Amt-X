"""Fault-injected socket regressions for the loopback test peer (no USB)."""
import importlib.util
from pathlib import Path
import struct
import unittest
from unittest.mock import Mock, patch


spec = importlib.util.spec_from_file_location(
    "fastboot_tcp_differential", Path(__file__).with_name("differential.py")
)
audit = importlib.util.module_from_spec(spec)
spec.loader.exec_module(audit)


def frame(data):
    return struct.pack(">Q", len(data)) + data


class ScriptedClient:
    def __init__(self, events):
        self.events = list(events)
        self.sent = []

    def settimeout(self, value):
        pass

    def recv(self, count):
        if not self.events:
            return b""
        event = self.events.pop(0)
        if isinstance(event, BaseException):
            raise event
        if len(event) > count:
            self.events.insert(0, event[count:])
        return event[:count]

    def sendall(self, data):
        self.sent.append(data)

    def __enter__(self):
        return self

    def __exit__(self, *args):
        pass


class ScriptedServer:
    def __init__(self, client):
        self.client = client
        self.closed = False

    def accept(self):
        return self.client, ("127.0.0.1", 12345)

    def close(self):
        self.closed = True


DOWNLOAD = b"FB01" + frame(b"download:00000004") + frame(b"data")
RESET = lambda: ConnectionResetError(10054, "Connection forcibly closed by peer")


class PeerShutdownTests(unittest.TestCase):
    def run_peer(self, events, **options):
        peer = audit.Peer(**options)
        peer.server.close()
        client = ScriptedClient(events)
        server = ScriptedServer(client)
        peer.server = server
        peer.run()
        self.assertTrue(server.closed)
        return peer, client

    def assert_protocol_error(self, peer):
        self.assertIsNotNone(peer.error, "Premature disconnect must fail the peer")

    def test_complete_download_rejection_accepts_boundary_reset(self):
        peer, client = self.run_peer([DOWNLOAD, RESET()], faildownload=True)
        self.assertIsNone(peer.error)
        self.assertEqual(["download:00000004"], peer.commands)
        self.assertEqual([b"data"], peer.payloads)
        self.assertIn(frame(b"FAILdownload rejected"), client.sent)

    def test_complete_flash_rejection_accepts_boundary_reset(self):
        peer, client = self.run_peer(
            [DOWNLOAD + frame(b"flash:boot"), RESET()], failflash=True
        )
        self.assertIsNone(peer.error)
        self.assertEqual(["download:00000004", "flash:boot"], peer.commands)
        self.assertIn(frame(b"FAILflash rejected"), client.sent)

    def test_complete_rejections_accept_graceful_close(self):
        for options, data in (
            ({"faildownload": True}, DOWNLOAD),
            ({"failflash": True}, DOWNLOAD + frame(b"flash:boot")),
        ):
            with self.subTest(options=options):
                peer, _ = self.run_peer([data], **options)
                self.assertIsNone(peer.error)

    def test_reset_before_rejection_is_error(self):
        for data in (b"", b"FB01", DOWNLOAD):
            with self.subTest(data=data):
                peer, _ = self.run_peer([data, RESET()])
                self.assert_protocol_error(peer)

    def test_reset_after_partial_header_is_error_even_after_rejection(self):
        peer, _ = self.run_peer([DOWNLOAD + b"\x00", RESET()], faildownload=True)
        self.assert_protocol_error(peer)

    def test_reset_during_payload_is_error(self):
        peer, _ = self.run_peer(
            [b"FB01" + frame(b"download:00000004") + struct.pack(">Q", 4) + b"da", RESET()],
            faildownload=True,
        )
        self.assert_protocol_error(peer)
        self.assertEqual([], peer.payloads)

    def test_command_after_rejection_is_observed_and_rejected(self):
        peer, _ = self.run_peer([DOWNLOAD + frame(b"flash:boot")], faildownload=True)
        self.assert_protocol_error(peer)
        self.assertIn("flash:boot", peer.commands)

    def test_truncated_eof_is_error(self):
        for data in (
            b"FB",
            b"FB01\x00",
            b"FB01" + struct.pack(">Q", 4) + b"ge",
            b"FB01" + frame(b"download:00000004") + struct.pack(">Q", 4) + b"da",
            DOWNLOAD + b"\x00",
        ):
            with self.subTest(data=data):
                peer, _ = self.run_peer([data], faildownload=True)
                self.assert_protocol_error(peer)

    def test_successful_command_accepts_graceful_boundary_close(self):
        peer, client = self.run_peer([DOWNLOAD + frame(b"flash:boot")])
        self.assertIsNone(peer.error)
        self.assertEqual(2, client.sent.count(frame(b"OKAY")))

    def test_fragmented_valid_exchange_is_accepted(self):
        data = DOWNLOAD + frame(b"flash:boot")
        peer, _ = self.run_peer([data[i:i + 1] for i in range(len(data))])
        self.assertIsNone(peer.error)
        self.assertEqual([b"data"], peer.payloads)

    def test_payload_header_eof_and_reset_are_errors(self):
        prefix = b"FB01" + frame(b"download:00000004")
        for events in ([prefix], [prefix, RESET()]):
            with self.subTest(events=events):
                peer, _ = self.run_peer(events, faildownload=True)
                self.assert_protocol_error(peer)
                self.assertEqual([], peer.payloads)

    def test_failed_terminal_response_send_is_not_accepted_as_shutdown(self):
        peer = audit.Peer(faildownload=True)
        peer.server.close()
        client = ScriptedClient([DOWNLOAD])
        original_sendall = client.sendall

        def sendall(data):
            if data == frame(b"FAILdownload rejected"):
                raise RESET()
            original_sendall(data)

        client.sendall = sendall
        peer.server = ScriptedServer(client)
        peer.run()
        self.assert_protocol_error(peer)

    def test_execute_rejects_unfinished_peer_instead_of_reporting_success(self):
        peer = audit.Peer()
        peer.server.close()
        peer.thread = Mock()
        peer.thread.is_alive.return_value = True
        result = audit.subprocess.CompletedProcess([], 0, "", "")
        with patch.object(audit.subprocess, "run", return_value=result):
            with self.assertRaisesRegex(RuntimeError, "peer did not finish"):
                peer.execute(Path("unused-fixture.img"))


if __name__ == "__main__":
    unittest.main()
