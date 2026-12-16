#!/usr/bin/env python3
"""Download published Maven artifacts and compare them with this release build."""
import base64
import hashlib
import json
import os
from pathlib import Path
import urllib.request
import xml.etree.ElementTree as E

ROOT = Path(__file__).resolve().parents[1]
ns = '{http://maven.apache.org/POM/4.0.0}'
credentials = base64.b64encode((os.environ['GITHUB_ACTOR'] + ':' + os.environ['GITHUB_TOKEN']).encode()).decode()
records = []
for project in [ROOT, ROOT / 'jql-spring']:
    pom = project / 'build/publications/mavenJava/pom-default.xml'
    model = E.parse(pom).getroot()
    group, artifact, version = (model.findtext(ns + name) for name in ['groupId', 'artifactId', 'version'])
    files = [(pom, f'{artifact}-{version}.pom')]
    files += [(project / 'build/libs' / f'{artifact}-{version}{suffix}.jar', f'{artifact}-{version}{suffix}.jar') for suffix in ['', '-sources', '-javadoc']]
    for local, filename in files:
        url = f'https://maven.pkg.github.com/lemadane/jql/{group.replace(".", "/")}/{artifact}/{version}/{filename}'
        request = urllib.request.Request(url, headers={'Authorization': 'Basic ' + credentials})
        with urllib.request.urlopen(request, timeout=60) as response:
            content = response.read()
        expected = hashlib.sha256(local.read_bytes()).hexdigest()
        if hashlib.sha256(content).hexdigest() != expected:
            raise SystemExit('Published checksum mismatch: ' + filename)
        records.append({'artifact': filename, 'sha256': expected, 'verified': True})
        print('Verified:', filename)
(ROOT / 'build/github-package-verification.json').write_text(json.dumps(records, indent=2) + '\n')
