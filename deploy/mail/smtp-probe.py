#!/usr/bin/env python3
"""Private SMTP readiness probe. Never prints recipient, message content or secrets."""
import email.message
import email.utils
import json
import os
from pathlib import Path
import re
import smtplib
import ssl
import sys
import uuid


class RoutedSMTP(smtplib.SMTP):
    # Keep logical host for TLS hostname validation; connect to a specified private address.
    route = '127.0.0.1'
    def _get_socket(self, host, port, timeout):
        return super()._get_socket(self.route, port, timeout)


def main():
    if os.geteuid() != 0:
        raise SystemExit('Root operator probe required')
    os.umask(0o077)
    mode, config_path = sys.argv[1:]
    if mode not in ('negative', 'positive', 'send'):
        raise SystemExit('Unknown probe mode')
    config = json.loads(Path(config_path).read_text())
    recipient = config['recipient']
    if not re.fullmatch(r"[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9.-]+", recipient):
        raise SystemExit('Invalid single-recipient configuration')
    RoutedSMTP.route = '127.0.0.1' if mode == 'negative' else '172.31.42.1'
    with RoutedSMTP('mail.evagita.ru', 2525, timeout=10) as smtp:
        smtp.ehlo()
        if 'auth' in smtp.esmtp_features:
            raise RuntimeError('Unexpected public authentication surface')
        code, _ = smtp.mail('no-reply@evagita.ru')
        if code != 530:
            raise RuntimeError('SMTP accepted plaintext transaction')
        smtp.starttls(context=ssl.create_default_context())
        smtp.ehlo()
        code, _ = smtp.mail('no-reply@evagita.ru')
        if code == 250:
            code, _ = smtp.rcpt(recipient)
        elif mode != 'negative' or code < 500 or code == 530:
            raise RuntimeError('Unexpected sender response')
        smtp.rset()
        if mode == 'negative':
            if code < 500 or code == 530:
                raise RuntimeError('Untrusted host was not denied after verified TLS')
            print('UNTRUSTED_RELAY_REJECTED_TLS_VERIFIED')
            return
        if code != 250:
            raise RuntimeError('Authorized backend namespace cannot submit')
        code, _ = smtp.mail('wrong-sender@example.invalid')
        if code == 250:
            code, _ = smtp.rcpt(recipient)
        smtp.rset()
        if code < 500:
            raise RuntimeError('Sender allowlist not enforced')
        if mode == 'positive':
            print('BACKEND_NAMESPACE_TLS_AND_SENDER_GUARDS_PASS_NO_DATA')
            return
        ledger = Path('/var/lib/evagita-mail-probe')
        if not ledger.exists():
            ledger.mkdir(mode=0o700)
        if ledger.is_symlink() or ledger.stat().st_uid != 0 or ledger.stat().st_mode & 0o777 != 0o700:
            raise RuntimeError('Unsafe probe ledger')
        attempt = ledger / 'attempt.json'
        message_id = '<smtp-readiness-' + uuid.uuid4().hex + '@evagita.ru>'
        record = {'messageId': message_id, 'accepted': False, 'attempted': True}
        with attempt.open('x') as output:
            json.dump(record, output)
        attempt.chmod(0o600)
        message = email.message.EmailMessage()
        message['From'] = 'EvaGita <no-reply@evagita.ru>'
        message['To'] = recipient
        message['Subject'] = 'Проверка почтовой доставки EvaGita'
        message['Date'] = email.utils.formatdate(usegmt=True)
        message['Message-ID'] = message_id
        message.set_content('Это одно проверочное письмо EvaGita.\nПроверяется доставка почты с mail.evagita.ru.\nhttps://evagita.ru\n')
        smtp.send_message(message)
        record['accepted'] = True
        attempt.write_text(json.dumps(record))
        print('ONE_TEST_EMAIL_SMTP_ACCEPTED; inbox placement requires recipient confirmation')


if __name__ == '__main__':
    try:
        main()
    except Exception as failure:
        # SMTP exceptions may contain recipient/server response text: never print them.
        print('PROBE_STOP', type(failure).__name__, 'smtp_code', getattr(failure, 'smtp_code', None))
        raise SystemExit(1)
