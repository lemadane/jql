#!/usr/bin/env python3
"""Create private config/token files without printing credentials or overwriting files."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import secrets

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--config', type=Path, required=True)
parser.add_argument('--token-file', type=Path, required=True)
args = parser.parse_args()
if args.config.resolve() == args.token_file.resolve() or args.config.exists() or args.token_file.exists():
    parser.error('Choose two different, nonexistent output files')
root = Path(__file__).resolve().parents[1]
config = json.loads((root / 'jql-mcp/config/example.json').read_text())
token = secrets.token_urlsafe(48)
config['clients'][0]['tokenSha256'] = hashlib.sha256(token.encode()).hexdigest()
created = []
try:
    for path, contents in [(args.token_file, token + '\n'), (args.config, json.dumps(config, indent=2) + '\n')]:
        with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), 'w') as output:
            created.append(path)
            output.write(contents)
except Exception:
    for path in created:
        path.unlink()
    raise
print('Created private configuration and token files. Review the table and tenant policy before starting.')
