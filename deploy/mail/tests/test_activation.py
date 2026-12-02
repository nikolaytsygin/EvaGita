import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch

ROOT = Path(__file__).parents[1]

def load(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / (name + '.py'))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module

activation = load('activate-mail-host')
probe = load('smtp-probe')

class FakeSMTP:
    def __init__(self, mode, wrong_sender_accepted=False):
        self.mode = mode
        self.tls = False
        self.sender = None
        self.esmtp_features = {}
        self.wrong_sender_accepted = wrong_sender_accepted
        self.data_calls = 0
    def __enter__(self):
        return self
    def __exit__(self, *args):
        return False
    def ehlo(self):
        pass
    def mail(self, sender):
        self.sender = sender
        return (250 if self.tls else 530), b''
    def rcpt(self, recipient):
        if self.mode == 'negative' or (self.sender.startswith('wrong-') and not self.wrong_sender_accepted):
            return 554, b'Private response not for logs'
        return 250, b''
    def starttls(self, context):
        self.tls = True
        if not context.check_hostname or context.verify_mode != 2:
            raise AssertionError('TLS hostname/chain validation required')
    def rset(self):
        pass
    def send_message(self, message):
        self.data_calls += 1
        raise AssertionError('No mail in readiness probes')

class ActivationTests(unittest.TestCase):
    def test_master_disables_public_smtp_preserves_transports(self):
        original = 'smtp inet n - n - - smtpd\n  -o example=yes\n# comment\npickup unix n - n 60 1 pickup\n'
        result = activation.master_config(original)
        active = [line for line in result.splitlines() if not line.startswith('#')]
        self.assertEqual(active, ['pickup unix n - n 60 1 pickup', '127.0.0.1:2525 inet n - n - - smtpd', '172.31.42.1:2525 inet n - n - - smtpd'])
    def test_unexpected_public_service_stops(self):
        with self.assertRaises(RuntimeError):
            activation.master_config('submission inet n - n - - smtpd\n')
    def execute_probe(self, mode, smtp):
        with patch.object(probe.os, 'geteuid', return_value=0), patch.object(probe.sys, 'argv', ['probe', mode, 'private.json']), patch.object(probe.Path, 'read_text', return_value='{"recipient":"approved@example.invalid"}'), patch.object(probe, 'RoutedSMTP', return_value=smtp), patch('builtins.print'):
            probe.main()
        self.assertEqual(smtp.data_calls, 0)
    def test_untrusted_denied_after_verified_tls(self):
        self.execute_probe('negative', FakeSMTP('negative'))
    def test_trusted_checks_tls_and_sender_without_data(self):
        self.execute_probe('positive', FakeSMTP('positive'))
    def test_sender_allowlist_failure_stops(self):
        with self.assertRaises(RuntimeError):
            self.execute_probe('positive', FakeSMTP('positive', wrong_sender_accepted=True))
    def test_root_required_before_network(self):
        with patch.object(probe.os, 'geteuid', return_value=1000), self.assertRaises(SystemExit):
            probe.main()

if __name__ == '__main__':
    unittest.main()
