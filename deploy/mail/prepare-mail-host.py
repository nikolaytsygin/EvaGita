#!/usr/bin/env python3
"""Root-only, first-install preparation. Leaves mail services MASKED and sends nothing.
No existing web/app config, credentials, Docker resources or DNS are changed.
"""
import hashlib
import json
import os
from pathlib import Path
import pwd
import shutil
import socket
import subprocess
import datetime


def run(*args, **kwargs):
    return subprocess.run(args, check=True, text=True, **kwargs)


def baseline():
    if os.environ.get('DOCKER_HOST') or run('docker', 'context', 'show', capture_output=True).stdout.strip() != 'default':
        raise SystemExit('STOP: unexpected Docker target')
    ids = run('docker', 'ps', '-aq', capture_output=True).stdout.split()
    containers = []
    if ids:
        for item in json.loads(run('docker', 'inspect', *ids, capture_output=True).stdout):
            containers.append({k: item[k] for k in ('Id', 'Name', 'Image', 'RestartCount')}
                              | {'status': item['State']['Status'], 'started': item['State']['StartedAt']})
    configs = {}
    for name in ('/etc/nginx/nginx.conf', '/etc/nginx/sites-available/evagita', '/etc/nginx/sites-available/evagita-app'):
        file = Path(name)
        if file.is_file():
            configs[name] = hashlib.sha256(file.read_bytes()).hexdigest()
    return {'containers': sorted(containers, key=lambda x: x['Id']), 'nginx_config_hashes': configs,
            'nginx_pid': run('systemctl', 'show', 'nginx', '--property=MainPID', '--value', capture_output=True).stdout.strip()}


def main():
    os.environ['PATH'] = '/usr/sbin:/usr/bin:/sbin:/bin'
    if os.geteuid() != 0:
        raise SystemExit('STOP: use normal interactive sudo; no password arguments/environment')
    if socket.gethostname() not in ('cv8074019', 'cv8074019.novalocal'):
        raise SystemExit('STOP: unexpected host')
    if shutil.which('postconf') or shutil.which('opendkim'):
        raise SystemExit('STOP: an existing mail installation requires a separate review')
    for unit in ('postfix.service', 'postfix@.service', 'opendkim.service'):
        if Path('/etc/systemd/system', unit).exists() or Path('/etc/systemd/system', unit).is_symlink():
            raise SystemExit('STOP: existing service override/mask')
    if Path('/etc/postfix/main.cf').exists() or Path('/etc/opendkim.conf').exists():
        raise SystemExit('STOP: existing mail configuration requires review')
    policy = Path('/usr/sbin/policy-rc.d')
    if policy.exists() or policy.is_symlink():
        raise SystemExit('STOP: existing package service-start policy; do not overwrite')
    base = Path('/var/backups') / ('evagita-mail-preparation-' + datetime.datetime.now(datetime.timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
    os.umask(0o077)
    base.mkdir(mode=0o700)
    initial = baseline()
    (base / 'baseline.json').write_text(json.dumps(initial, indent=2))
    for name in ('/etc/aliases', '/etc/mailname'):
        file = Path(name)
        if file.is_file():
            shutil.copyfile(file, base / (file.name + '.original'))
    before = run('ss', '-ltnH', capture_output=True).stdout
    if any(line.split()[3].rsplit(':', 1)[-1] in ('25', '465', '587', '2525', '8891') for line in before.splitlines()):
        raise SystemExit('STOP: a mail-related port is occupied')
    (base / 'listeners-before.txt').write_text(before)
    package_env = os.environ.copy()
    package_env.update(DEBIAN_FRONTEND='noninteractive', NEEDRESTART_MODE='l')
    # Standard Debian package hook, temporary and exclusive. Masks remain as the second barrier.
    content = b'#!/bin/sh\nexit 101\n'
    with policy.open('xb') as stream:
        stream.write(content)
    policy.chmod(0o700)
    identity = policy.stat().st_ino
    try:
        run('systemctl', 'mask', 'postfix.service', 'postfix@.service', 'opendkim.service')
        run('apt-get', 'update', env=package_env, stdout=(base / 'apt-update.log').open('w'), stderr=subprocess.STDOUT)
        plan = run('apt-get', '-s', '--no-install-recommends', 'install', 'postfix', 'opendkim', 'opendkim-tools', env=package_env, capture_output=True).stdout
        (base / 'package-plan.txt').write_text(plan)
        if any(line.startswith('Remv ') or (line.startswith('Inst ') and '[' in line.split('(', 1)[0]) for line in plan.splitlines()):
            raise SystemExit('STOP: package plan changes existing packages; review the protected plan')
        run('debconf-set-selections', input='postfix postfix/main_mailer_type select No configuration\n', env=package_env)
        with (base / 'apt-install.log').open('w') as log:
            run('apt-get', '-y', '--no-upgrade', '--no-install-recommends', 'install', 'postfix', 'opendkim', 'opendkim-tools', env=package_env, stdout=log, stderr=subprocess.STDOUT)
        account = pwd.getpwnam('opendkim')
        for parent in (Path('/etc/opendkim'), Path('/etc/opendkim/keys')):
            if not parent.exists():
                parent.mkdir(mode=0o750)
                parent.chmod(0o750)
                os.chown(parent, 0, account.pw_gid)
            elif parent.is_symlink() or parent.stat().st_uid != 0 or parent.stat().st_gid != account.pw_gid or parent.stat().st_mode & 0o777 != 0o750:
                raise SystemExit('STOP: review existing DKIM directory ownership/permissions')
        directory = Path('/etc/opendkim/keys/evagita.ru')
        directory.mkdir(mode=0o700, exist_ok=False)
        run('opendkim-genkey', '-b', '2048', '-d', 'evagita.ru', '-s', 'evagita202612', '-D', str(directory), stdout=subprocess.DEVNULL)
        os.chown(directory, account.pw_uid, account.pw_gid)
        directory.chmod(0o700)
        for path in directory.iterdir():
            os.chown(path, account.pw_uid, account.pw_gid)
            path.chmod(0o600)
        for unit in ('postfix.service', 'opendkim.service'):
            state = subprocess.run(['systemctl', 'is-active', unit], text=True, capture_output=True).stdout.strip()
            if state == 'active':
                raise SystemExit('STOP: unexpected mail service activation; no automatic cleanup')
        after = run('ss', '-ltnH', capture_output=True).stdout
        if any(line.split()[3].rsplit(':', 1)[-1] in ('25', '465', '587', '2525', '8891') for line in after.splitlines()):
            raise SystemExit('STOP: unexpected mail listener; no automatic cleanup')
        (base / 'listeners-after.txt').write_text(after)
        final = baseline()
        (base / 'final.json').write_text(json.dumps(final, indent=2))
        if final != initial:
            raise SystemExit('STOP: existing app resources or Nginx changed; preserve evidence and diagnose')
        (base / 'PREPARED-NOT-ACTIVE').write_text('Packages and private DKIM key prepared. No SMTP activation, DNS mutation or test mail.\n')
        print('PREPARED, NOT ACTIVE. Evidence:', base)
        print('Public DKIM TXT record only (the private key is never printed):')
        print((directory / 'evagita202612.txt').read_text())
        print('Publish this public record; next step requires validated DNS, TLS configuration and a reviewed activation procedure.')
    finally:
        # Never overwrite/remove somebody else's policy, including after a partial installation.
        if policy.exists() and not policy.is_symlink() and policy.stat().st_ino == identity and hashlib.sha256(policy.read_bytes()).digest() == hashlib.sha256(content).digest():
            policy.unlink()


if __name__ == '__main__':
    main()
