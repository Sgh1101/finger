; 핑거 리모컨 PC – 윈도우 설치 파일 (NSIS)
; 파이썬(경량판)과 필요한 부품이 모두 들어 있어서 따로 설치할 것이 없음.
; 빌드: ./build_windows_installer.sh  →  dist/FingerRemotePC-Setup.exe
Unicode true
!include "MUI2.nsh"
!ifndef APPDIR
  !define APPDIR "build/app"
!endif
!ifndef VERSION
  !define VERSION "1.0"
!endif

Name "핑거 리모컨 PC"
OutFile "dist/FingerRemotePC-Setup.exe"
InstallDir "$PROGRAMFILES64\FingerRemotePC"
RequestExecutionLevel admin          ; 방화벽 허용 규칙을 대신 만들어 주기 위해 필요
SetCompressor /SOLID lzma
BrandingText "핑거 리모컨"
VIProductVersion "${VERSION}.0.0"
VIAddVersionKey "ProductName" "Finger Remote PC"
VIAddVersionKey "FileDescription" "Finger Remote PC Installer"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "LegalCopyright" "Finger Remote"

!define MUI_ICON "${APPDIR}\icon.ico"
!define MUI_UNICON "${APPDIR}\icon.ico"
!define MUI_WELCOMEPAGE_TITLE "핑거 리모컨 PC 설치"
!define MUI_WELCOMEPAGE_TEXT "폰의 핑거 리모컨 앱으로 이 컴퓨터를 무선 마우스처럼 조작할 수 있게 해 줍니다.$\r$\n$\r$\n'설치'를 누르면 끝입니다. 다른 프로그램을 따로 설치할 필요가 없습니다."
!define MUI_FINISHPAGE_TITLE "설치 완료!"
!define MUI_FINISHPAGE_TEXT "바탕화면의 '핑거 리모컨 PC' 아이콘으로 언제든 실행할 수 있습니다.$\r$\n실행하면 브라우저에 PIN이 표시됩니다."
!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_TEXT "지금 실행"
!define MUI_FINISHPAGE_RUN_FUNCTION RunApp
!define MUI_FINISHPAGE_SHOWREADME
!define MUI_FINISHPAGE_SHOWREADME_TEXT "윈도우 시작할 때 자동으로 켜기"
!define MUI_FINISHPAGE_SHOWREADME_NOTCHECKED
!define MUI_FINISHPAGE_SHOWREADME_FUNCTION AddStartup

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "Korean"

!define RUNCMD '"$INSTDIR\python\pythonw.exe" "$INSTDIR\finger_pc.py"'
!define UNINST_KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\FingerRemotePC"

; 실행 중인 이전 버전 종료 (이 프로그램의 pythonw만 골라서)
!macro StopRunning
  nsExec::Exec `powershell -NoProfile -ExecutionPolicy Bypass -Command "Get-CimInstance Win32_Process -Filter \"Name='pythonw.exe'\" | Where-Object { $$_.ExecutablePath -like '*FingerRemotePC*' } | ForEach-Object { Stop-Process -Id $$_.ProcessId -Force }"`
  Pop $0
!macroend

Section "Install"
  SetShellVarContext all
  !insertmacro StopRunning
  SetOutPath "$INSTDIR"
  File /r "${APPDIR}\*.*"

  ; 바로가기
  CreateShortcut "$DESKTOP\핑거 리모컨 PC.lnk" "$INSTDIR\python\pythonw.exe" '"$INSTDIR\finger_pc.py"' "$INSTDIR\icon.ico"
  CreateDirectory "$SMPROGRAMS\핑거 리모컨"
  CreateShortcut "$SMPROGRAMS\핑거 리모컨\핑거 리모컨 PC.lnk" "$INSTDIR\python\pythonw.exe" '"$INSTDIR\finger_pc.py"' "$INSTDIR\icon.ico"
  CreateShortcut "$SMPROGRAMS\핑거 리모컨\제거.lnk" "$INSTDIR\uninstall.exe"

  ; 방화벽: 이 프로그램만 들어오는 연결 허용 (폰이 연결할 수 있게). PIN으로 보호, 틀리면 차단.
  nsExec::Exec 'netsh advfirewall firewall delete rule name="Finger Remote PC"'
  Pop $0
  nsExec::Exec 'netsh advfirewall firewall add rule name="Finger Remote PC" dir=in action=allow program="$INSTDIR\python\pythonw.exe" enable=yes profile=private,public'
  Pop $0

  ; 제거 정보 (설정 › 앱에 표시)
  WriteUninstaller "$INSTDIR\uninstall.exe"
  WriteRegStr HKLM "${UNINST_KEY}" "DisplayName" "핑거 리모컨 PC"
  WriteRegStr HKLM "${UNINST_KEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKLM "${UNINST_KEY}" "Publisher" "Finger Remote"
  WriteRegStr HKLM "${UNINST_KEY}" "DisplayIcon" "$INSTDIR\icon.ico"
  WriteRegStr HKLM "${UNINST_KEY}" "UninstallString" '"$INSTDIR\uninstall.exe"'
  WriteRegDWORD HKLM "${UNINST_KEY}" "NoModify" 1
  WriteRegDWORD HKLM "${UNINST_KEY}" "NoRepair" 1
SectionEnd

Function RunApp
  Exec '${RUNCMD}'
FunctionEnd

Function AddStartup
  SetShellVarContext current
  CreateShortcut "$SMSTARTUP\핑거 리모컨 PC.lnk" "$INSTDIR\python\pythonw.exe" '"$INSTDIR\finger_pc.py"' "$INSTDIR\icon.ico"
FunctionEnd

Section "Uninstall"
  SetShellVarContext all
  !insertmacro StopRunning
  nsExec::Exec 'netsh advfirewall firewall delete rule name="Finger Remote PC"'
  Pop $0
  Delete "$DESKTOP\핑거 리모컨 PC.lnk"
  RMDir /r "$SMPROGRAMS\핑거 리모컨"
  SetShellVarContext current
  Delete "$SMSTARTUP\핑거 리모컨 PC.lnk"
  RMDir /r "$INSTDIR"
  DeleteRegKey HKLM "${UNINST_KEY}"
SectionEnd
