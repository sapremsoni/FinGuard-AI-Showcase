"""Expire the registration bucket used by synthetic tests on the local Compose ingress."""
import hashlib
import ipaddress
import re
import subprocess

log = subprocess.check_output(["docker", "compose", "logs", "-t", "--no-color", "frontend"], text=True)
matches = re.findall(r'^\S+\s+\|\s+\S+\s+(\S+) register \d{3} ', log, re.MULTILINE)
if not matches:
    raise SystemExit("No fixture registration was found in the ingress log")
peer = str(ipaddress.ip_address(matches[-1]))
bucket = hashlib.sha256(("register-ip:" + peer).encode()).hexdigest()
subprocess.run([
    "docker", "compose", "exec", "-T", "postgres", "sh", "-ec",
    'exec psql -XAt -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v bucket="$1"',
    "sh", bucket,
], input="UPDATE auth_rate_limits SET expires_at = now() WHERE bucket = :'bucket' AND expires_at > now();",
   text=True, check=True)
