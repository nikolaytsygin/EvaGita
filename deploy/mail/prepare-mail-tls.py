#!/usr/bin/env python3
"""Obtain a dedicated SMTP certificate. No mail activation or application deployment."""
import base64
import datetime
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess
import time
import urllib.request
import uuid

DOMAIN = 'mail.evagita.ru'
PUBLIC_KEY_SHA256 = '00bd474d342e89f88134a70ae2063097e94791a224907d1431075a8ae280c172'
KEY = Path('/etc/opendkim/keys/evagita.ru/evagita202612.private')
PREPARED = Path('/var/backups/evagita-mail-preparation-20261202T074222Z/PREPARED-NOT-ACTIVE')
AVAILABLE = Path('/etc/nginx/sites-available/evagita-mail-acme')
ENABLED = Path('/etc/nginx/sites-enabled/evagita-mail-acme')
WEBROOT = Path('/var/lib/evagita-mail-acme')
FAILED_ATTEMPT = Path('/var/backups/evagita-mail-tls-20261202T080234Z')
LEGACY_PROBE = 'eg-probe-a534b8832d8c44b9880bd44900eae35e'


def run(*args, **kwargs):
    return subprocess.run(args, check=kwargs.pop("check", True), **kwargs)


def baseline():
    if os.environ.get('DOCKER_HOST') or run('docker', 'context', 'show', capture_output=True, text=True).stdout.strip() != 'default':
        raise SystemExit('STOP: unexpected Docker target')
    ids = run('docker', 'ps', '-aq', capture_output=True, text=True).stdout.split()
    containers = []
    if ids:
        for item in json.loads(run('docker', 'inspect', *ids, capture_output=True, text=True).stdout):
            containers.append({k: item[k] for k in ('Id', 'Name', 'Image', 'RestartCount')}
                              | {'status': item['State']['Status'], 'started': item['State']['StartedAt']})
    configs = {str(p): hashlib.sha256(p.read_bytes()).hexdigest() for p in
               map(Path, ('/etc/nginx/nginx.conf', '/etc/nginx/sites-available/evagita', '/etc/nginx/sites-available/evagita-app')) if p.is_file()}
    return {'containers': sorted(containers, key=lambda x: x['Id']), 'configs': configs,
            'nginx_pid': run('systemctl', 'show', 'nginx', '--property=MainPID', '--value', capture_output=True, text=True).stdout.strip()}


def dns_key(endpoint):
    request = urllib.request.Request(endpoint + 'name=evagita202612._domainkey.evagita.ru&type=TXT',
                                     headers={'accept': 'application/dns-json'})
    with urllib.request.urlopen(request, timeout=10) as response:
        data = json.load(response)
    texts = [a['data'] for a in data.get('Answer', []) if a['type'] == 16]
    for text in texts:
        text = ''.join(re.findall(r'"([^\"]*)"', text)) if text.startswith('"') else text
        for field in text.replace(' ', '').split(';'):
            if field.startswith('p='):
                return hashlib.sha256(base64.b64decode(field[2:], validate=True)).hexdigest()
    raise SystemExit('STOP: published DKIM key unavailable')


def wait_for_route(host, port, path, expected, evidence, timeout=15, interval=0.25):
    """Only a direct exact response proves readiness. Redirects never count as success."""
    deadline = time.monotonic() + timeout
    attempt = 0
    while True:
        attempt += 1
        connection = http.client.HTTPConnection(host, port, timeout=min(2, max(0.05, deadline - time.monotonic())))
        result = {'host': host, 'attempt': attempt, 'matches': False}
        try:
            connection.request('GET', path, headers={'Host': DOMAIN, 'Connection': 'close', 'Cache-Control': 'no-cache'})
            if connection.sock is not None:
                result['peer'] = connection.sock.getpeername()[0]
            response = connection.getresponse()
            body = response.read(4096)
            result.update(status=response.status, bytes=len(body), sha256=hashlib.sha256(body).hexdigest(),
                          redirect=300 <= response.status < 400,
                          matches=response.status == 200 and body == expected.encode())
        except (OSError, http.client.HTTPException) as failure:
            result['error'] = type(failure).__name__
        finally:
            connection.close()
        with evidence.open('a') as log:
            log.write(json.dumps(result) + '\n')
        if result['matches']:
            return
        if time.monotonic() >= deadline:
            raise RuntimeError('Direct ACME readiness failed: ' + json.dumps(result))
        time.sleep(min(interval, max(0, deadline - time.monotonic())))


def verify_resume_webroot(root, expected_uid=0):
    """Admit only this failed attempt's known diagnostic tree; never remove its probe."""
    allowed = {'.well-known', '.well-known/acme-challenge', '.well-known/acme-challenge/' + LEGACY_PROBE}
    if root.is_symlink() or not root.is_dir() or root.stat().st_uid != expected_uid or root.stat().st_mode & 0o777 != 0o755:
        raise SystemExit('STOP: unexpected existing ACME webroot')
    actual = set()
    for path in root.rglob('*'):
        relative = path.relative_to(root).as_posix()
        actual.add(relative)
        if relative not in allowed or path.is_symlink() or path.stat().st_uid != expected_uid:
            raise SystemExit('STOP: unrelated ACME webroot content; preserve and review')
        if relative.endswith(LEGACY_PROBE):
            if not path.is_file() or path.stat().st_nlink != 1 or path.stat().st_mode & 0o777 != 0o644 or not re.fullmatch('[0-9a-f]{32}', path.read_text()):
                raise SystemExit('STOP: unexpected diagnostic probe')
        elif not path.is_dir() or path.stat().st_mode & 0o777 != 0o755:
            raise SystemExit('STOP: unexpected ACME directory')
    if actual != allowed:
        raise SystemExit('STOP: incomplete prior ACME attempt; preserve and review')


def previous_probe_metadata():
    """Return only statuses of our unique old probe; never export access-log contents."""
    matches = []
    with Path('/var/log/nginx/access.log').open('rb') as log:
        log.seek(0, 2)
        size = log.tell()
        log.seek(max(0, size - 2 * 1024 * 1024))
        for raw in log:
            if ('/.well-known/acme-challenge/' + LEGACY_PROBE + ' ').encode() not in raw:
                continue
            fields = raw.decode(errors='replace').split()
            if len(fields) >= 9 and fields[8].isdigit():
                matches.append({'status': int(fields[8]), 'loopback': fields[0] in ('127.0.0.1', '::1')})
    return matches[-10:]


def main():
    os.environ['PATH'] = '/usr/sbin:/usr/bin:/sbin:/bin'
    if os.geteuid() != 0:
        raise SystemExit('STOP: use normal interactive sudo')
    if socket.gethostname() not in ('cv8074019', 'cv8074019.novalocal') or not PREPARED.is_file():
        raise SystemExit('STOP: unexpected host or missing preparation receipt')
    for unit in ('postfix.service', 'opendkim.service'):
        if run('systemctl', 'is-enabled', unit, check=False, capture_output=True, text=True).stdout.strip() != 'masked':
            raise SystemExit('STOP: mail service no longer masked')
    for endpoint in ('https://dns.google/resolve?', 'https://cloudflare-dns.com/dns-query?'):
        if dns_key(endpoint) != PUBLIC_KEY_SHA256:
            raise SystemExit('STOP: DKIM identity differs from approved public record')
    public = run('openssl', 'pkey', '-in', str(KEY), '-pubout', '-outform', 'DER', capture_output=True).stdout
    if hashlib.sha256(public).hexdigest() != PUBLIC_KEY_SHA256:
        raise SystemExit('STOP: server DKIM key does not match DNS')
    source = Path(__file__).with_name('mail-acme.conf')
    if hashlib.sha256(source.read_bytes()).hexdigest() != '53400b74f8d3cba4d42e643ff46fae8fca9677103ac4619224ca40a1d7ee25b2':
        raise SystemExit('STOP: ACME candidate changed')
    if any(p.exists() or p.is_symlink() for p in (AVAILABLE, ENABLED, Path('/etc/letsencrypt/live') / DOMAIN)):
        raise SystemExit('STOP: existing mail TLS resources require review; do not overwrite')
    resume = WEBROOT.exists() or WEBROOT.is_symlink()
    if resume:
        if FAILED_ATTEMPT.is_symlink() or not FAILED_ATTEMPT.is_dir() or FAILED_ATTEMPT.stat().st_uid != 0:
            raise SystemExit('STOP: missing trusted failed-attempt evidence')
        saved = FAILED_ATTEMPT / 'baseline.json'
        if saved.is_symlink() or not saved.is_file() or saved.stat().st_uid != 0 or saved.stat().st_mode & 0o777 != 0o600:
            raise SystemExit('STOP: invalid baseline evidence file')
        previous = json.loads(saved.read_text())
        if baseline() != previous:
            raise SystemExit('STOP: existing application baseline differs from failed attempt')
        verify_resume_webroot(WEBROOT)
    accounts = list(Path('/etc/letsencrypt/accounts/acme-v02.api.letsencrypt.org/directory').glob('*'))
    accounts = [p for p in accounts if p.is_dir()]
    if len(accounts) != 1:
        raise SystemExit('STOP: select the existing ACME account explicitly; no new account registration')
    os.umask(0o077)
    base = Path('/var/backups') / ('evagita-mail-tls-' + datetime.datetime.now(datetime.timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
    base.mkdir(mode=0o700)
    original = baseline()
    (base / 'baseline.json').write_text(json.dumps(original, indent=2))
    if resume:
        try:
            previous_statuses = previous_probe_metadata()
        except OSError:
            previous_statuses = []
        (base / 'previous-probe-statuses.json').write_text(json.dumps(previous_statuses))
        print('PREVIOUS_PROBE_SANITIZED:', json.dumps(previous_statuses))
    for name in original['configs']:
        shutil.copyfile(name, base / (Path(name).name + '.original'))
    for name in original['configs']:
        if re.search(r'server_name\s+[^;]*\bmail\.evagita\.ru\b', Path(name).read_text()):
            raise SystemExit('STOP: mail domain already declared in an existing vhost')
    rendered = run('nginx', '-T', capture_output=True, text=True).stdout
    if re.search(r'(?m)^\s*server_name\s+[^;]*\bmail\.evagita\.ru\b', rendered):
        raise SystemExit('STOP: mail domain already declared in the active configuration')
    del rendered
    created = linked = loaded = False
    try:
        with (base / 'nginx-before.log').open('w') as log:
            run('nginx', '-t', stdout=log, stderr=subprocess.STDOUT)
        if not resume:
            WEBROOT.mkdir(mode=0o755)
            WEBROOT.chmod(0o755)
        else:
            (base / 'resumed-from.txt').write_text(str(FAILED_ATTEMPT) + '\nOld webroot/probe preserved.\n')
        with AVAILABLE.open('xb') as output:
            output.write(source.read_bytes())
        AVAILABLE.chmod(0o644)
        created = True
        ENABLED.symlink_to(AVAILABLE)
        linked = True
        with (base / 'nginx-candidate.log').open('w') as log:
            run('nginx', '-t', stdout=log, stderr=subprocess.STDOUT)
        loaded = True
        run('systemctl', 'reload', 'nginx')
        challenge = WEBROOT / '.well-known/acme-challenge'
        challenge.mkdir(parents=True, mode=0o755, exist_ok=resume)
        challenge.parent.chmod(0o755)
        challenge.chmod(0o755)
        probe = challenge / ('eg-probe-' + uuid.uuid4().hex)
        token = uuid.uuid4().hex
        with probe.open('x') as output:
            output.write(token)
        probe.chmod(0o644)
        for host in ('127.0.0.1', DOMAIN):
            wait_for_route(host, 80, '/.well-known/acme-challenge/' + probe.name, token, base / 'route-probes.jsonl')
        probe.unlink()  # only this script's non-secret challenge probe
        (base / 'certbot.ini').write_text('# Dedicated mail certificate. Explicit command-line options only.\n')
        with (base / 'certbot.log').open('w') as log:
            run('certbot', '--config', str(base / 'certbot.ini'), '--logs-dir', str(base / 'certbot-logs'), 'certonly', '--webroot', '--webroot-path', str(WEBROOT), '--domain', DOMAIN,
                '--cert-name', DOMAIN, '--account', accounts[0].name, '--non-interactive', '--agree-tos', '--no-directory-hooks',
                stdout=log, stderr=subprocess.STDOUT, preexec_fn=lambda: os.umask(0o022), timeout=900)
        live = Path('/etc/letsencrypt/live') / DOMAIN
        run('openssl', 'x509', '-in', str(live / 'cert.pem'), '-noout', '-checkhost', DOMAIN, stdout=subprocess.DEVNULL)
        run('openssl', 'x509', '-in', str(live / 'cert.pem'), '-noout', '-checkend', '1209600', stdout=subprocess.DEVNULL)
        run('openssl', 'verify', '-CAfile', '/etc/ssl/certs/ca-certificates.crt', '-untrusted', str(live / 'chain.pem'),
            str(live / 'cert.pem'), stdout=subprocess.DEVNULL)
        final = baseline()
        (base / 'final.json').write_text(json.dumps(final, indent=2))
        if final != original:
            raise RuntimeError('Existing application resources or original vhosts changed')
        for unit in ('postfix.service', 'opendkim.service'):
            if run('systemctl', 'is-enabled', unit, check=False, capture_output=True, text=True).stdout.strip() != 'masked':
                raise RuntimeError('Unexpected mail activation')
        (base / 'TLS-PREPARED-MAIL-INACTIVE').write_text('Dedicated certificate verified. Existing app preserved. SMTP not activated.\n')
        print('TLS_PREPARED, MAIL_INACTIVE. Evidence:', base)
        print('Certificate:', live / 'fullchain.pem')
        print('Existing website vhosts and app containers preserved. Private keys were not printed.')
    except BaseException:
        # Roll back only our new vhost. Never overwrite an original config or revoke certificates.
        if linked and ENABLED.is_symlink() and ENABLED.readlink() == AVAILABLE:
            ENABLED.unlink()
        if created and AVAILABLE.is_file() and hashlib.sha256(AVAILABLE.read_bytes()).digest() == hashlib.sha256(source.read_bytes()).digest():
            AVAILABLE.unlink()
        if loaded:
            run('nginx', '-t')
            run('systemctl', 'reload', 'nginx')
        print('STOP: TLS preparation failed; own vhost rolled back. Evidence retained:', base)
        raise


if __name__ == '__main__':
    main()
