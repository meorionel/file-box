# -*- coding: utf-8 -*-
Unicode true
!include "MUI2.nsh"
!include "x64.nsh"
!ifndef PAYLOAD_DIR
 !error "PAYLOAD_DIR is required"
!endif
!ifndef INSTALLER_OUT
 !error "INSTALLER_OUT is required"
!endif
!ifndef APP_VERSION
 !define APP_VERSION "0.1.0"
!endif

Name "File Box"
OutFile "${INSTALLER_OUT}"
InstallDir "$LOCALAPPDATA\Programs\FileBox"
InstallDirRegKey HKCU "Software\FileBox\Installer" "InstallDir"
RequestExecutionLevel user
SetCompressor /SOLID lzma
SetDatablockOptimize on
BrandingText "File Box"
Icon "${PAYLOAD_DIR}/assets/filebox.ico"
UninstallIcon "${PAYLOAD_DIR}/assets/filebox.ico"

!define MUI_ABORTWARNING
!define MUI_FINISHPAGE_RUN "$INSTDIR\filebox.exe"
!define MUI_FINISHPAGE_RUN_TEXT "启动 File Box"
!define MUI_FINISHPAGE_RUN_NOTCHECKED
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_COMPONENTS
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "SimpChinese"
!insertmacro MUI_LANGUAGE "English"

Function .onInit
 SetShellVarContext current
 SetRegView 64
 ${IfNot} ${RunningX64}
  MessageBox MB_OK|MB_ICONSTOP "File Box 需要 64 位 Windows。"
  Abort
 ${EndIf}
FunctionEnd

!macro RequireStopped PREFIX
${PREFIX}_retry:
 IfFileExists "$INSTDIR\filebox.exe" 0 ${PREFIX}_done
 System::Call 'kernel32::CreateFileW(w "$INSTDIR\filebox.exe", i 0x40000000, i 1, p 0, i 3, i 0, p 0) p.r0'
 StrCmp $0 "-1" ${PREFIX}_locked
 System::Call 'kernel32::CloseHandle(p r0)'
 Goto ${PREFIX}_done
${PREFIX}_locked:
 MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "请先从托盘退出 File Box，再重试。若仍失败，请检查安装目录权限。" IDRETRY ${PREFIX}_retry
 Abort
${PREFIX}_done:
!macroend

Section "File Box（必选）" Main
 SectionIn RO
 !insertmacro RequireStopped install
 SetShellVarContext current
 SetRegView 64
 SetOutPath "$INSTDIR"
 File "${PAYLOAD_DIR}/filebox.exe"
 SetOutPath "$INSTDIR\client"
 File /r "${PAYLOAD_DIR}/client/*"
 SetOutPath "$INSTDIR\assets"
 File /r "${PAYLOAD_DIR}/assets/*"
 SetOutPath "$INSTDIR"
 WriteUninstaller "$INSTDIR\Uninstall.exe"
 CreateDirectory "$SMPROGRAMS\File Box"
 CreateShortcut "$SMPROGRAMS\File Box\File Box.lnk" "$INSTDIR\filebox.exe" "" "$INSTDIR\assets\filebox.ico"
 CreateShortcut "$SMPROGRAMS\File Box\卸载 File Box.lnk" "$INSTDIR\Uninstall.exe"
 WriteRegStr HKCU "Software\FileBox\Installer" "InstallDir" "$INSTDIR"
 WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FileBox" "DisplayName" "File Box"
 WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FileBox" "DisplayVersion" "${APP_VERSION}"
 WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FileBox" "InstallLocation" "$INSTDIR"
 WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FileBox" "DisplayIcon" "$INSTDIR\filebox.exe"
 WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FileBox" "UninstallString" '$\"$INSTDIR\Uninstall.exe$\"'
 WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FileBox" "QuietUninstallString" '$\"$INSTDIR\Uninstall.exe$\" /S'
 WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FileBox" "NoModify" 1
 WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FileBox" "NoRepair" 1
SectionEnd

Section /o "桌面快捷方式"
 CreateShortcut "$DESKTOP\File Box.lnk" "$INSTDIR\filebox.exe" "" "$INSTDIR\assets\filebox.ico"
SectionEnd

Section "Uninstall"
 !insertmacro RequireStopped uninstall
 SetShellVarContext current
 SetRegView 64
 ; Delete the Run entry only if it belongs to this installation.
 ReadRegStr $0 HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "FileBox"
 StrCpy $1 '$\"$INSTDIR\filebox.exe$\"'
 StrLen $2 $1
 StrCpy $3 $0 $2
 StrCmp $3 $1 0 +2
 DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "FileBox"
 Delete "$INSTDIR\filebox.exe"
 RMDir /r "$INSTDIR\client"
 RMDir /r "$INSTDIR\assets"
 Delete "$INSTDIR\Uninstall.exe"
 Delete "$DESKTOP\File Box.lnk"
 RMDir /r "$SMPROGRAMS\File Box"
 DeleteRegKey HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\FileBox"
 DeleteRegKey HKCU "Software\FileBox\Installer"
 RMDir "$INSTDIR"
 ; User data ($LOCALAPPDATA\FileBox) is intentionally retained.
SectionEnd
