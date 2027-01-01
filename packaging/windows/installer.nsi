Unicode true
RequestExecutionLevel user
SetCompressor zlib
ManifestDPIAware true
!include "MUI2.nsh"
!include "x64.nsh"
!include "FileFunc.nsh"
!include "WordFunc.nsh"
!define UNKEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\LifePilot"
!define WVKEY "Software\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}"
Name "LifePilot ${VERSION}"
OutFile "${OUTPUT}"
InstallDir "$LOCALAPPDATA\Programs\LifePilot"
Icon "${ICON}"
!define MUI_ABORTWARNING
!define MUI_FINISHPAGE_RUN "$INSTDIR\LifePilot.exe"
!define MUI_FINISHPAGE_SHOWREADME
!define MUI_FINISHPAGE_SHOWREADME_FUNCTION SetupAI
!define MUI_FINISHPAGE_SHOWREADME_TEXT "$(AIChoice)"
!define MUI_FINISHPAGE_SHOWREADME_NOTCHECKED
!insertmacro MUI_PAGE_WELCOME
!define MUI_PAGE_CUSTOMFUNCTION_LEAVE CheckDirectory
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"
!insertmacro MUI_LANGUAGE "SimpChinese"
LangString AIChoice ${LANG_ENGLISH} "Set up Docker + Qwen3.5 4B (optional, several GB)"
LangString AIChoice ${LANG_SIMPCHINESE} "自动部署 Docker 和 Qwen3.5 4B（可选，需下载数 GB）"
LangString ReuseDir ${LANG_ENGLISH} "Upgrade in the existing folder. To relocate, uninstall LifePilot first. Your workspace is kept."
LangString ReuseDir ${LANG_SIMPCHINESE} "请在原目录升级。如需迁移安装位置，请先卸载旧程序，个人数据将保留。"
Var Previous
Var ExtractOnly
Var WorkspaceLock

!define PS "$WINDIR\System32\WindowsPowerShell\v1.0\powershell.exe"
!define NATIVEPS "$WINDIR\Sysnative\WindowsPowerShell\v1.0\powershell.exe"
!define AIARGS '-NoProfile -ExecutionPolicy RemoteSigned -File "$INSTDIR\ai\LocalAI.ps1"'
Function SetupAI
  Exec '"${NATIVEPS}" ${AIARGS} -Interactive'
FunctionEnd

Function CheckDirectory
  ${If} $Previous != ""
  ${AndIf} $Previous != $INSTDIR
    MessageBox MB_ICONEXCLAMATION|MB_OK "$(ReuseDir)" /SD IDOK
    StrCpy $INSTDIR $Previous
    Abort
  ${EndIf}
FunctionEnd

Function .onInit
  ${IfNot} ${RunningX64}
    MessageBox MB_OK|MB_ICONSTOP "LifePilot requires 64-bit Windows." /SD IDOK
    Abort
  ${EndIf}
  ; The smoke test extracts the same payload without registering it.
  ${GetParameters} $0
  ClearErrors
  ${GetOptions} $0 "/EXTRACTONLY" $1
  IfErrors normal
  ReadEnvStr $INSTDIR "LIFEPILOT_EXTRACT_DIR"
  ${If} $INSTDIR == ""
    Abort
  ${EndIf}
  StrCpy $ExtractOnly 1
  Return
normal:
  SetRegView 64
  ReadRegStr $Previous HKCU "${UNKEY}" "InstallLocation"
  ; Older installations registered DisplayIcon only.
  ${If} $Previous == ""
    ReadRegStr $0 HKCU "${UNKEY}" "DisplayIcon"
    ${If} $0 != ""
      ${GetParent} "$0" $Previous
    ${EndIf}
  ${EndIf}
  ${If} $Previous != ""
    StrCpy $INSTDIR $Previous
  ${EndIf}
  IfSilent done
  !insertmacro MUI_LANGDLL_DISPLAY
done:
FunctionEnd

Function CheckBrowser
  SetRegView 32
  ReadRegStr $0 HKLM "${WVKEY}" "pv"
  ReadRegStr $1 HKCU "${WVKEY}" "pv"
  ${If} $0 == ""
  ${AndIf} $1 == ""
    InitPluginsDir
    SetOutPath "$PLUGINSDIR"
    File "/oname=WebView2Setup.exe" "${WEBVIEW}"
    ExecWait '"$PLUGINSDIR\WebView2Setup.exe" /silent /install' $2
    ReadRegStr $0 HKLM "${WVKEY}" "pv"
    ReadRegStr $1 HKCU "${WVKEY}" "pv"
    ${If} $0 == ""
    ${AndIf} $1 == ""
      MessageBox MB_OK|MB_ICONSTOP "Connect to the internet and retry WebView2 setup. 请联网后重试 WebView2 安装。" /SD IDOK
      Abort
    ${EndIf}
  ${EndIf}
FunctionEnd

; Run the same transaction on the private test target and the per-user install.
!macro Update operation
  ClearErrors
  ExecWait '"$PLUGINSDIR\update.exe" ${operation} "$INSTDIR" "$PLUGINSDIR\files.sha256"' $2
  IfErrors failed
  StrCmp $2 0 +2
    Goto failed
!macroend

Section "LifePilot"
  SetShellVarContext current
  System::Call 'kernel32::CreateMutexW(p 0, i 0, w "Local\LifePilotInstaller") p.r8 ?e'
  Pop $9
  StrCmp $8 0 failed
  StrCmp $9 183 failed
  ${If} $ExtractOnly != 1
    Call CheckBrowser
    ; An open desktop workspace holds this file until both services exit.
    ${If} ${FileExists} "$LOCALAPPDATA\app.lifepilot.desktop\runtime\desktop.lock"
      System::Call 'kernel32::CreateFileW(w "$LOCALAPPDATA\app.lifepilot.desktop\runtime\desktop.lock", i 0x80000000, i 0, p 0, i 3, i 0, p 0) p.r7'
      StrCmp $7 -1 failed
      StrCpy $WorkspaceLock $7
    ${EndIf}
  ${EndIf}
  InitPluginsDir
  SetOutPath "$PLUGINSDIR"
  File "/oname=update.exe" "${UPDATER}"
  File "/oname=files.sha256" "${HASHES}"
  ${GetParent} "$INSTDIR" $0
  CreateDirectory "$0"
  !insertmacro Update prepare
  ${If} ${FileExists} "$INSTDIR\LifePilot.exe"
    ${GetFileVersion} "$INSTDIR\LifePilot.exe" $1
    ${VersionCompare} "$1" "${VERSION}.0" $2
    StrCmp $2 1 downgrade
  ${EndIf}

  SetOutPath "$INSTDIR.lp-update\candidate"
  SetOverwrite on
  AllowSkipFiles off
  File /r "${PAYLOAD}\*"
  ${If} $ExtractOnly != 1
    WriteUninstaller "$INSTDIR.lp-update\candidate\Uninstall.exe"
    IfErrors failed
  ${EndIf}
  ; Release the staging directory before either rename.
  SetOutPath "$PLUGINSDIR"
  !insertmacro Update activate
  ${If} $ExtractOnly != 1
    SetOutPath "$INSTDIR"
    CreateShortCut "$SMPROGRAMS\LifePilot.lnk" "$INSTDIR\LifePilot.exe"
    CreateShortCut "$DESKTOP\LifePilot.lnk" "$INSTDIR\LifePilot.exe"
    SetRegView 64
    CreateShortCut "$SMPROGRAMS\LifePilot - Local AI.lnk" "${PS}" '${AIARGS} -Interactive' "$INSTDIR\LifePilot.exe"
    CreateShortCut "$SMPROGRAMS\LifePilot - Stop AI.lnk" "${PS}" '${AIARGS} -Stop -Interactive' "$INSTDIR\LifePilot.exe"
    WriteRegStr HKCU "${UNKEY}" "InstallLocation" "$INSTDIR"
    WriteRegStr HKCU "${UNKEY}" "DisplayName" "LifePilot"
    WriteRegStr HKCU "${UNKEY}" "DisplayVersion" "${VERSION}"
    WriteRegStr HKCU "${UNKEY}" "DisplayIcon" "$INSTDIR\LifePilot.exe"
    WriteRegStr HKCU "${UNKEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
    WriteRegDWORD HKCU "${UNKEY}" "NoModify" 1
    WriteRegDWORD HKCU "${UNKEY}" "NoRepair" 1
  ${EndIf}
  ${If} $WorkspaceLock != ""
    StrCpy $7 $WorkspaceLock
    System::Call 'kernel32::CloseHandle(p r7)'
  ${EndIf}
  Goto done
downgrade:
  !insertmacro Update recover
  MessageBox MB_ICONSTOP|MB_OK "A newer version is installed. 已安装更高版本。" /SD IDOK
  SetErrorLevel 4
  Abort
failed:
  MessageBox MB_ICONSTOP|MB_OK "Setup could not complete. Close LifePilot and retry this installer to recover. 安装未完成，请关闭应用后重新运行安装程序恢复。" /SD IDOK
  SetErrorLevel 3
  Abort
done:
SectionEnd

Section "Uninstall"
  SetShellVarContext current
  SetRegView 64
  ${If} ${FileExists} "$LOCALAPPDATA\LifePilot\desktop-ai.enabled"
    StrCpy $2 1
    ExecWait '"${NATIVEPS}" ${AIARGS} -Stop' $2
    ${If} $2 != 0
      MessageBox MB_ICONEXCLAMATION|MB_OKCANCEL "Could not stop local AI. Start Docker and retry, or continue and remove the lifepilot-desktop-ai project in Docker Desktop later. 本地 AI 未停止。请启动 Docker 后重试，或继续卸载后手动移除 lifepilot-desktop-ai 项目。" /SD IDOK IDOK +2
      Abort
    ${EndIf}
  ${EndIf}
  Delete "$SMPROGRAMS\LifePilot - Local AI.lnk"
  Delete "$SMPROGRAMS\LifePilot - Stop AI.lnk"
  Delete "$SMPROGRAMS\LifePilot.lnk"
  Delete "$DESKTOP\LifePilot.lnk"
  ; Only clear the opt-in command registered by this installation.
  ReadRegStr $0 HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "LifePilot"
  ${If} $0 == '"$INSTDIR\LifePilot.exe" --background'
    DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "LifePilot"
  ${EndIf}
  DeleteRegKey HKCU "${UNKEY}"
  ; Remove only shipped files. The per-user workspace lives outside the install directory.
  !include "${CLEANUP}"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
SectionEnd
