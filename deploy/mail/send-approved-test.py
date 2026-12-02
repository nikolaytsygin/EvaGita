#!/usr/bin/env python3
"""Send the previously approved single SMTP test; never retries an attempted DATA."""
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import socket
import subprocess

EVIDENCE = Path('/var/backups/evagita-mail-activation-20261202T083552Z')
BACKEND = 'evagita-first-20261120-backend-1'


def main():
    os.umask(0o077)
    os.environ['PATH'] = '/usr/sbin:/usr/bin:/sbin:/bin'
    if os.geteuid() != 0 or socket.gethostname() not in ('cv8074019', 'cv8074019.novalocal'):
        raise SystemExit('STOP: expected root operator on approved host')
    if not (EVIDENCE / 'ACTIVE-NO-MAIL-SENT').is_file():
        raise SystemExit('STOP: successful private activation receipt missing')
    if Path('/var/lib/evagita-mail-probe/attempt.json').exists():
        raise SystemExit('STOP: test already attempted; inspect evidence, do not resend')
    manifest = {}
    for line in (Path(__file__).parent / 'SHA256SUMS.activation').read_text().splitlines():
        digest, name = line.split('  ', 1)
        manifest[name] = digest
    for name in ('smtp-probe.py', 'prepare-mail-tls.py', 'probe.json'):
        path = EVIDENCE / name
        if path.is_symlink() or path.stat().st_uid != 0 or hashlib.sha256(path.read_bytes()).hexdigest() != manifest[name]:
            raise SystemExit('STOP: root activation evidence changed')
    spec = importlib.util.spec_from_file_location('helpers', EVIDENCE / 'prepare-mail-tls.py')
    helpers = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(helpers)
    if helpers.baseline() != json.loads((EVIDENCE / 'after.json').read_text()):
        raise SystemExit('STOP: application/Nginx baseline changed')
    for unit in ('postfix', 'opendkim'):
        subprocess.run(['systemctl', 'is-active', '--quiet', unit], check=True)
    item = json.loads(subprocess.run(['docker', 'inspect', BACKEND], check=True, capture_output=True, text=True).stdout)[0]
    net = item['NetworkSettings']['Networks']['evagita-first-20261120_release']
    if item['State'].get('Health', {}).get('Status') != 'healthy' or net['IPAddress'] != '172.31.42.4' or net['Gateway'] != '172.31.42.1':
        raise SystemExit('STOP: backend health/network changed')
    result = subprocess.run(['nsenter', '--target', str(item['State']['Pid']), '--net', '/usr/bin/python3', '-I', str(EVIDENCE / 'smtp-probe.py'), 'send', str(EVIDENCE / 'probe.json')], capture_output=True, text=True, timeout=90)
    # The reviewed probe emits only sanitized status, never SMTP response text.
    (EVIDENCE / 'single-test-result.json').write_text(json.dumps({'exitCode': result.returncode, 'stdout': result.stdout, 'stderrPresent': bool(result.stderr)}))
    print(result.stdout.strip())
    if result.returncode:
        raise SystemExit('STOP: single-test probe failed; do not retry before diagnosis')
    if helpers.baseline() != json.loads((EVIDENCE / 'after.json').read_text()):
        raise SystemExit('STOP: application/Nginx baseline changed after submission')
    print('APPLICATION_BASELINE_PRESERVED. SMTP acceptance does not prove recipient delivery.')


if __name__ == '__main__':
    main()
