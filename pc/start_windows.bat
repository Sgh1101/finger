@echo off
chcp 65001 >nul
title 핑거 리모컨 PC
cd /d "%~dp0"

rem 1) 파이썬이 없으면 설치 (윈도우 10/11 기본 설치 도구 winget 사용)
where python >nul 2>nul
if errorlevel 1 (
  echo [1/3] 파이썬이 없어서 설치합니다. 잠시 기다려 주세요...
  winget install -e --id Python.Python.3.12 --scope user --accept-source-agreements --accept-package-agreements
  echo.
  echo 파이썬 설치가 끝났습니다. 이 창을 닫고 start_windows.bat 을 한 번 더 실행해 주세요.
  pause
  exit /b
)

rem 2) 필요한 부품 설치 (처음 한 번만 시간이 걸림)
echo [2/3] 필요한 부품 확인 중...
python -m pip install --user -q --disable-pip-version-check -r requirements.txt

rem 3) 실행 (검은 창 없이 프로그램 창만 뜸)
echo [3/3] 핑거 리모컨 PC 실행!
start "" pythonw finger_pc.py
echo 방화벽 허용 창이 뜨면 "개인 네트워크"를 허용해 주세요.
timeout /t 5 >nul
