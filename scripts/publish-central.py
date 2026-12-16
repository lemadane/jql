#!/usr/bin/env python3
"""Upload, inspect, or publish a signed Jql bundle through the Central Publisher API.
Credentials are read from CENTRAL_USERNAME/CENTRAL_PASSWORD or ~/.gradle/gradle.properties.
They are never passed as command-line arguments or written to release state.
"""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import urllib.error
import urllib.parse
import urllib.request
import uuid
import zipfile

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('action', choices=['validate', 'upload', 'status', 'publish'])
parser.add_argument('--bundle', type=Path, default=ROOT / 'build/distributions/jql-0.1.0-central-bundle.zip')
parser.add_argument('--state', type=Path, default=ROOT / 'build/central-deployment.json')
args = parser.parse_args()

if args.action in ['validate', 'upload']:
    with zipfile.ZipFile(args.bundle) as bundle:
        names = bundle.namelist()
        if len(set(names)) != len(names):
            raise SystemExit('Duplicate bundle paths')
        for artifact in ['jql', 'jql-spring']:
            prefix = f'io/github/lemadane/{artifact}/0.1.0/{artifact}-0.1.0'
            for suffix in ['.pom', '.jar', '-sources.jar', '-javadoc.jar']:
                if prefix + suffix not in names:
                    raise SystemExit('Missing artifact: ' + prefix + suffix)
        payloads = [name for name in names if name.endswith(('.pom', '.jar', '.module'))]
        with tempfile.TemporaryDirectory(prefix='jql-bundle-check-') as directory:
            path = Path(directory) / 'artifact'
            signature = Path(directory) / 'artifact.asc'
            for name in payloads:
                if name + '.asc' not in names:
                    raise SystemExit('Missing signature: ' + name)
                data = bundle.read(name)
                for algorithm in ['md5', 'sha1']:
                    checksum = name + '.' + algorithm
                    if checksum not in names or bundle.read(checksum).decode().strip() != hashlib.new(algorithm, data).hexdigest():
                        raise SystemExit('Missing or invalid checksum: ' + checksum)
                path.write_bytes(data); signature.write_bytes(bundle.read(name + '.asc'))
                verified = subprocess.run(['gpg', '--batch', '--verify', str(signature), str(path)], capture_output=True)
                if verified.returncode:
                    raise SystemExit('Invalid signature: ' + name)
        print('Verified signed bundle:', len(payloads), 'artifacts')
    if args.action == 'validate':
        raise SystemExit(0)

properties = {}
path = Path.home() / '.gradle/gradle.properties'
if path.exists():
    for line in path.read_text().splitlines():
        if '=' in line and not line.lstrip().startswith(('#', '!')):
            key, value = line.split('=', 1)
            properties[key.strip()] = value.strip()
username = os.environ.get('CENTRAL_USERNAME') or properties.get('mavenCentralUsername')
password = os.environ.get('CENTRAL_PASSWORD') or properties.get('mavenCentralPassword')
if not username or not password:
    raise SystemExit('Central publishing credentials are not configured')
encoded = base64.b64encode((username + ':' + password).encode()).decode()

def request(path, body=b'', content_type=None):
    headers = {'Authorization': 'Bearer ' + encoded}
    if content_type:
        headers['Content-Type'] = content_type
    req = urllib.request.Request('https://central.sonatype.com/api/v1/publisher/' + path,
                                 data=body, headers=headers, method='POST')
    try:
        with urllib.request.urlopen(req, timeout=90) as response:
            return response.read().decode()
    except urllib.error.HTTPError as error:
        # Error descriptions may echo identity; never echo credential values.
        message = error.read().decode(errors='replace')
        for secret in [username, password, encoded]:
            message = message.replace(secret, '[redacted]')
        raise SystemExit(f'Central HTTP {error.code}: {message[:4000]}')

if args.action == 'upload':
    if args.state.exists():
        raise SystemExit('Deployment state already exists; inspect its status before another upload')
    boundary = 'jql-' + uuid.uuid4().hex
    bundle = args.bundle.read_bytes()
    body = (f'--{boundary}\r\nContent-Disposition: form-data; name="bundle"; filename="jql-0.1.0-central-bundle.zip"\r\n'
            'Content-Type: application/octet-stream\r\n\r\n').encode() + bundle + f'\r\n--{boundary}--\r\n'.encode()
    deployment = request('upload?' + urllib.parse.urlencode({'name': 'Jql 0.1.0', 'publishingType': 'USER_MANAGED'}),
                         body, 'multipart/form-data; boundary=' + boundary).strip()
    uuid.UUID(deployment)
    state = {'deploymentId': deployment, 'bundleSha256': hashlib.sha256(bundle).hexdigest()}
    args.state.parent.mkdir(parents=True, exist_ok=True)
    args.state.write_text(json.dumps(state, indent=2) + '\n')
    print('Uploaded deployment:', deployment)
else:
    state = json.loads(args.state.read_text())
    deployment = str(uuid.UUID(state['deploymentId']))
    if args.action == 'publish':
        status = json.loads(request('status?' + urllib.parse.urlencode({'id': deployment})))
        if status['deploymentState'] != 'VALIDATED':
            raise SystemExit('Deployment must be VALIDATED before publication: ' + status['deploymentState'])
        request('deployment/' + deployment)
        print('Publication requested:', deployment)
    else:
        status = json.loads(request('status?' + urllib.parse.urlencode({'id': deployment})))
        state['status'] = status
        args.state.write_text(json.dumps(state, indent=2) + '\n')
        print(json.dumps(status, indent=2))
