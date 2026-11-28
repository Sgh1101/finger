#!/usr/bin/env bash
# 윈도우 설치 파일(FingerRemotePC-Setup.exe)을 리눅스/맥에서 만듦. 필요: makensis, python3(pip), Pillow
set -euo pipefail
cd "$(dirname "$0")"
PYVER=3.12.8
B=build; rm -rf "$B" dist; mkdir -p "$B/wheels" "$B/app/python" dist

# 1) 윈도우용 경량 파이썬 (설치 없이 실행되는 공식 배포판)
curl -sSL -o "$B/embed.zip" "https://www.python.org/ftp/python/$PYVER/python-$PYVER-embed-amd64.zip"
(cd "$B/app/python" && unzip -q ../../embed.zip)

# 2) 윈도우에 필요한 부품만 (리눅스 전용 부품이 섞이지 않게 --no-deps로 직접 지정)
python3 -m pip download -q --no-deps --only-binary=:all: --platform win_amd64 --python-version 3.12 \
  --implementation cp -d "$B/wheels" "pynput==1.7.7" six ifaddr zeroconf
mkdir -p "$B/app/python/Lib/site-packages"
for w in "$B"/wheels/*.whl; do (cd "$B/app/python/Lib/site-packages" && unzip -q -o "../../../../../$w"); done
printf 'python312.zip\r\n.\r\nLib\\site-packages\r\n\r\nimport site\r\n' > "$B/app/python/python312._pth"

# 3) 프로그램 + 아이콘
cp finger_pc.py "$B/app/"
python3 make_icon.py "$B/app/icon.ico"

# 4) 설치 파일
makensis -V2 -DAPPDIR="$B/app" -DVERSION="${VERSION:-1.0}" installer.nsi
ls -la dist/
