#!/bin/sh
set -eu
cd "$(dirname "$0")"
mvn -q -f LifeAdmin/pom.xml package -DskipTests -Dcodename1.platform=javascript -Dcodename1.buildTarget=local-javascript
web=server/target/classes/static
mkdir -p "$web"
unzip -oq LifeAdmin/common/target/lifeadmin-common-1.0-SNAPSHOT.zip -d "$web"
# This connected-only client must never cache authenticated pages for offline use.
python3 - "$web/index.html" <<'PY'
from pathlib import Path
import sys
p=Path(sys.argv[1])
p.write_text(p.read_text().replace('</head>', '<link rel="stylesheet" href="pilot-client.css"></head>').replace('<script src="cn1-pwa.js"></script>', '').replace("window.cn1CORSProxyURL='/cn1-cors-proxy?_target=';", "window.cn1CORSProxyURL='';"))
PY
mvn -q -f server/pom.xml package
