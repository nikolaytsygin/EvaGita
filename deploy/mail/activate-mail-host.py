#!/usr/bin/env python3
"""One-host, first activation only. No application deployment or message submission."""
import datetime
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import pwd
import shutil
import socket
import subprocess
import time

BACKEND = 'evagita-first-20261120-backend-1'
NETWORK = 'evagita-first-20261120_release'
FILES = ('main.cf', 'opendkim.conf', 'key.table', 'signing.table', 'trusted.hosts', 'evagita-senders.regexp', 'prepare-mail-tls.py', 'smtp-probe.py', 'probe.json')


def run(*args, **kwargs):
    return subprocess.run(args, check=kwargs.pop('check', True), **kwargs)


def master_config(original):
    """Disable only the distributor SMTP listener; reject unexpected active inet services."""
    result = []
    disabled = False
    for line in original.splitlines():
        if line and not line.startswith(('#', ' ', '\t')):
            fields = line.split()
            disabled = len(fields) > 1 and fields[1] == 'inet'
            if disabled and fields != ['smtp', 'inet', 'n', '-', 'n', '-', '-', 'smtpd']:
                raise RuntimeError('Unexpected inet service in master.cf')
        if disabled and line.strip() and not line.startswith('#'):
            line = '# disabled by EvaGita private submission: ' + line
        result.append(line)
    result += ['127.0.0.1:2525 inet n - n - - smtpd', '172.31.42.1:2525 inet n - n - - smtpd']
    return '\n'.join(result) + '\n'


def listeners():
    lines = run('ss', '-H', '-ltn', capture_output=True, text=True).stdout.splitlines()
    return {line.split()[3] for line in lines if line.split()[3].rsplit(':', 1)[-1] in ('25', '465', '587', '2525', '8891')}


def main():
    os.umask(0o077)
    os.environ['PATH'] = '/usr/sbin:/usr/bin:/sbin:/bin'
    if os.geteuid() != 0:
        raise SystemExit('STOP: use normal interactive sudo')
    if socket.gethostname() not in ('cv8074019', 'cv8074019.novalocal'):
        raise SystemExit('STOP: unexpected host')
    source = Path(__file__).resolve().parent
    # SHA256SUMS is externally verified by the operator before sudo.
    expected = {}
    for line in (source / 'SHA256SUMS').read_text().splitlines():
        digest, name = line.split('  ', 1)
        if name not in FILES + ('activate-mail-host.py',) or name in expected:
            raise SystemExit('STOP: unexpected manifest entry')
        expected[name] = digest
    if set(expected) != set(FILES + ('activate-mail-host.py',)):
        raise SystemExit('STOP: incomplete activation manifest')
    payload = {}
    for name in expected:
        path = source / name
        if path.is_symlink() or not path.is_file() or path.stat().st_nlink != 1:
            raise SystemExit('STOP: unsafe candidate file')
        payload[name] = path.read_bytes()
        if hashlib.sha256(payload[name]).hexdigest() != expected[name]:
            raise SystemExit('STOP: candidate checksum mismatch')
    evidence = Path('/var/backups') / ('evagita-mail-activation-' + datetime.datetime.now(datetime.timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
    evidence.mkdir(mode=0o700)
    for name, data in payload.items():
        (evidence / name).write_bytes(data)
    spec = importlib.util.spec_from_file_location('tls_helpers', evidence / 'prepare-mail-tls.py')
    helpers = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(helpers)
    before = helpers.baseline()
    (evidence / 'before.json').write_text(json.dumps(before))
    for unit in ('postfix.service', 'opendkim.service', 'postfix@.service'):
        if run('systemctl', 'is-enabled', unit, check=False, capture_output=True, text=True).stdout.strip() != 'masked':
            raise SystemExit('STOP: expected masked mail units')
    if listeners() or Path('/etc/postfix/main.cf').exists():
        raise SystemExit('STOP: existing mail listener or main.cf; review instead of overwrite')
    if not Path('/var/backups/evagita-mail-tls-20261202T082302Z').is_dir():
        raise SystemExit('STOP: expected successful TLS evidence missing')
    for endpoint in ('https://dns.google/resolve?', 'https://cloudflare-dns.com/dns-query?'):
        if helpers.dns_key(endpoint) != helpers.PUBLIC_KEY_SHA256:
            raise SystemExit('STOP: DKIM DNS identity mismatch')
    public = run('openssl', 'pkey', '-in', str(helpers.KEY), '-pubout', '-outform', 'DER', capture_output=True).stdout
    if hashlib.sha256(public).hexdigest() != helpers.PUBLIC_KEY_SHA256:
        raise SystemExit('STOP: DKIM private/public identity mismatch')
    cert = '/etc/letsencrypt/live/mail.evagita.ru/'
    run('openssl', 'verify', '-verify_hostname', 'mail.evagita.ru', '-CAfile', '/etc/ssl/certs/ca-certificates.crt', '-untrusted', cert + 'chain.pem', cert + 'cert.pem', capture_output=True)
    run('openssl', 'x509', '-in', cert + 'cert.pem', '-checkend', '1209600', '-noout', capture_output=True)
    item = json.loads(run('docker', 'inspect', BACKEND, capture_output=True, text=True).stdout)[0]
    net = item['NetworkSettings']['Networks'][NETWORK]
    if net['IPAddress'] != '172.31.42.4' or net['Gateway'] != '172.31.42.1' or item['State'].get('Health', {}).get('Status') != 'healthy':
        raise SystemExit('STOP: backend private network or health changed')
    run('nsenter', '--version', capture_output=True)
    original_master = Path('/etc/postfix/master.cf').read_text()
    new_master = master_config(original_master)
    queue = Path('/var/spool/postfix')
    if any(p.is_file() for name in ('active', 'deferred', 'incoming', 'maildrop', 'hold') for p in (queue / name).rglob('*')):
        raise SystemExit('STOP: preexisting mail queue; preserve and review')
    targets = {
        '/etc/postfix/main.cf': ('main.cf', 0o644),
        '/etc/postfix/evagita-senders.regexp': ('evagita-senders.regexp', 0o644),
        '/etc/opendkim.conf': ('opendkim.conf', 0o644),
        '/etc/opendkim/evagita/key.table': ('key.table', 0o640),
        '/etc/opendkim/evagita/signing.table': ('signing.table', 0o640),
        '/etc/opendkim/evagita/trusted.hosts': ('trusted.hosts', 0o640),
    }
    backup = {}
    paths = list(targets) + ['/etc/postfix/master.cf', '/etc/letsencrypt/renewal-hooks/deploy/evagita-postfix']
    for number, name in enumerate(paths):
        path = Path(name)
        if path.is_symlink():
            raise SystemExit('STOP: unexpected mail configuration symlink')
        if path.exists():
            st = path.stat()
            saved = evidence / ('original-' + str(number))
            shutil.copyfile(path, saved)
            backup[name] = (saved, st.st_mode & 0o777, st.st_uid, st.st_gid)
        else:
            backup[name] = None
    if Path('/etc/opendkim/evagita').exists() or Path(paths[-1]).exists():
        raise SystemExit('STOP: existing application-specific mail configuration')
    account = pwd.getpwnam('opendkim')
    started = False
    try:
        Path('/etc/opendkim/evagita').mkdir(mode=0o750)
        os.chown('/etc/opendkim/evagita', 0, account.pw_gid)
        for name, (candidate, mode) in targets.items():
            path = Path(name)
            path.write_bytes(payload[candidate])
            path.chmod(mode)
            if name.startswith('/etc/opendkim/evagita/'):
                os.chown(path, 0, account.pw_gid)
        Path('/etc/postfix/master.cf').write_text(new_master)
        Path('/etc/postfix/master.cf').chmod(0o644)
        runtime = Path('/run/opendkim')
        if runtime.is_symlink():
            raise RuntimeError('Unsafe OpenDKIM runtime directory')
        runtime.mkdir(mode=0o750, exist_ok=True)
        os.chown(runtime, account.pw_uid, account.pw_gid)
        if 'regexp' not in run('postconf', '-m', capture_output=True, text=True).stdout.split():
            raise RuntimeError('Required Postfix regexp map unavailable')
        run('postfix', 'check')
        run('opendkim', '-n', '-x', '/etc/opendkim.conf')
        run('opendkim-testkey', '-d', 'evagita.ru', '-s', 'evagita202612', '-k', str(helpers.KEY), capture_output=True)
        hook = Path(paths[-1])
        hook.write_text('#!/bin/sh\nset -eu\n[ "${RENEWED_LINEAGE:-}" = /etc/letsencrypt/live/mail.evagita.ru ] || exit 0\n/usr/bin/systemctl is-active --quiet postfix.service || exit 0\n/usr/sbin/postfix check\n/usr/sbin/postfix reload\n')
        hook.chmod(0o700)
        run('systemctl', 'unmask', 'postfix.service', 'postfix@.service', 'opendkim.service')
        started = True
        run('systemctl', 'start', 'opendkim.service')
        run('systemctl', 'start', 'postfix.service')
        deadline = time.monotonic() + 15
        desired = {'127.0.0.1:2525', '172.31.42.1:2525', '127.0.0.1:8891'}
        while listeners() != desired:
            if time.monotonic() >= deadline:
                raise RuntimeError('Mail listeners differ from private-only allowlist')
            time.sleep(0.25)
        run('/usr/bin/python3', '-I', str(evidence / 'smtp-probe.py'), 'negative', str(evidence / 'probe.json'))
        current = json.loads(run('docker', 'inspect', BACKEND, capture_output=True, text=True).stdout)[0]
        if current['Id'] != item['Id'] or current['State']['Pid'] != item['State']['Pid']:
            raise RuntimeError('Backend process changed before network probe')
        run('nsenter', '--target', str(item['State']['Pid']), '--net', '/usr/bin/python3', '-I', str(evidence / 'smtp-probe.py'), 'positive', str(evidence / 'probe.json'))
        after = helpers.baseline()
        (evidence / 'after.json').write_text(json.dumps(after))
        if before != after:
            raise RuntimeError('Existing application or Nginx baseline changed')
        for unit in ('opendkim.service', 'postfix.service'):
            run('systemctl', 'is-active', '--quiet', unit)
        run('systemctl', 'enable', 'opendkim.service', 'postfix.service')
        (evidence / 'ACTIVE-NO-MAIL-SENT').write_text('Private SMTP and verified TLS probes passed. Application untouched. No DATA sent.\n')
        print('SMTP_PRIVATE_ACTIVE_NO_MAIL_SENT. Evidence:', evidence)
        print('Next: one approved-recipient delivery probe; application worker remains unchanged.')
    except BaseException:
        if started:
            for unit in ('postfix.service', 'opendkim.service'):
                run('systemctl', 'stop', unit, check=False)
                run('systemctl', 'disable', unit, check=False, capture_output=True)
            run('systemctl', 'mask', 'postfix.service', 'postfix@.service', 'opendkim.service', check=False)
        for name, saved in backup.items():
            path = Path(name)
            if saved is None:
                if path.exists():
                    shutil.move(path, evidence / ('failed-' + name.replace('/', '_')))
            else:
                original, mode, uid, gid = saved
                path.write_bytes(original.read_bytes())
                path.chmod(mode)
                os.chown(path, uid, gid)
        print('STOP: mail configuration restored; keys/cert/queue/evidence retained:', evidence)
        raise


if __name__ == '__main__':
    main()
