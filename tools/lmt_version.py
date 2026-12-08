"""Use the Gradle release version for packaging and local client checks."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
match = re.search(r"(?m)^def releaseVersion = '([0-9][0-9a-zA-Z.-]*)'", (ROOT / 'build.gradle').read_text('utf8'))
if not match:
    raise ValueError('Missing releaseVersion in build.gradle')
VERSION = match[1]
JAR = f'loranamt-{VERSION}+mc26.jar'
LABEL = 'Alpha' + VERSION.split('-alpha.')[1] if '-alpha.' in VERSION else VERSION
