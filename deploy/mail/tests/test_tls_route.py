import contextlib
import http.server
import importlib.util
import json
import os
from pathlib import Path
import tempfile
import threading
import unittest

spec = importlib.util.spec_from_file_location('mail_tls', Path(__file__).parents[1] / 'prepare-mail-tls.py')
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


@contextlib.contextmanager
def server(respond):
    class Handler(http.server.BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass
        def do_GET(self):
            respond(self)
    instance = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Handler)
    thread = threading.Thread(target=instance.serve_forever, kwargs={'poll_interval': 0.01}, daemon=True)
    thread.start()
    try:
        yield instance.server_address[1]
    finally:
        instance.shutdown()
        instance.server_close()
        thread.join(timeout=2)


class TlsReadinessTest(unittest.TestCase):
    def test_waits_until_new_vhost_serves_exact_body(self):
        calls = []
        def respond(handler):
            calls.append(handler.headers['Host'])
            status = 308 if len(calls) <= 2 else 200
            handler.send_response(status)
            if status == 308:
                handler.send_header('Location', 'https://evagita.ru/')
            handler.end_headers()
            handler.wfile.write(b'expected-acme-proof' if status == 200 else b'old worker')
        with tempfile.TemporaryDirectory() as directory, server(respond) as port:
            evidence = Path(directory) / 'probes.jsonl'
            module.wait_for_route('127.0.0.1', port, '/probe', 'expected-acme-proof', evidence, timeout=1, interval=0.01)
            rows = [json.loads(line) for line in evidence.read_text().splitlines()]
            self.assertEqual([row['status'] for row in rows], [308, 308, 200])
            self.assertTrue(rows[-1]['matches'])
            self.assertEqual(calls, ['mail.evagita.ru'] * 3)

    def test_does_not_follow_redirect_even_if_target_contains_expected_body(self):
        target_calls = []
        def target(handler):
            target_calls.append(True)
            handler.send_response(200)
            handler.end_headers()
            handler.wfile.write(b'expected-acme-proof')
        with server(target) as target_port:
            def redirect(handler):
                handler.send_response(308)
                handler.send_header('Location', f'http://127.0.0.1:{target_port}/wrong-vhost')
                handler.end_headers()
            with tempfile.TemporaryDirectory() as directory, server(redirect) as port:
                with self.assertRaisesRegex(RuntimeError, '"redirect": true'):
                    module.wait_for_route('127.0.0.1', port, '/probe', 'expected-acme-proof', Path(directory) / 'probes.jsonl', timeout=0.05, interval=0.01)
        self.assertEqual(target_calls, [])

    def test_wrong_200_body_fails_without_logging_html(self):
        def respond(handler):
            handler.send_response(200)
            handler.end_headers()
            handler.wfile.write(b'<html>unrelated-private-page</html>')
        with tempfile.TemporaryDirectory() as directory, server(respond) as port:
            evidence = Path(directory) / 'probes.jsonl'
            with self.assertRaisesRegex(RuntimeError, '"matches": false'):
                module.wait_for_route('127.0.0.1', port, '/probe', 'expected-acme-proof', evidence, timeout=0.05, interval=0.01)
            self.assertNotIn('unrelated-private-page', evidence.read_text())

    def test_resume_preserves_known_probe_and_rejects_unrelated_files(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            root.chmod(0o755)
            challenge = root / '.well-known/acme-challenge'
            challenge.mkdir(parents=True)
            challenge.parent.chmod(0o755)
            challenge.chmod(0o755)
            probe = challenge / module.LEGACY_PROBE
            probe.write_text('a' * 32)
            probe.chmod(0o644)
            module.verify_resume_webroot(root, expected_uid=os.getuid())
            self.assertEqual(probe.read_text(), 'a' * 32)
            (challenge / 'do-not-touch').write_text('preserve')
            with self.assertRaises(SystemExit):
                module.verify_resume_webroot(root, expected_uid=os.getuid())
            self.assertEqual((challenge / 'do-not-touch').read_text(), 'preserve')

    def test_resume_rejects_symbolic_links(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            root.chmod(0o755)
            (root / '.well-known').symlink_to('/tmp')
            with self.assertRaises(SystemExit):
                module.verify_resume_webroot(root, expected_uid=os.getuid())


if __name__ == '__main__':
    unittest.main()
