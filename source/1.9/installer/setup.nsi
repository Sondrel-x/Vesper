Unicode true
RequestExecutionLevel user
!include "MUI2.nsh"
!include "x64.nsh"
!include "installation.nsh"
!ifndef VERSION
!define VERSION "2.2"
!endif
!define APP_NAME "Vesper Launcher"
!define APP_FOLDER "Vesper Launcher"
!define UNINSTALL_KEY "${UNINSTALL_ROOT}\$Registration"
Name "${APP_NAME}"
OutFile "../../../Vesper-Launcher-Setup-${VERSION}-Windows-x64.exe"
InstallDir "$LOCALAPPDATA\Programs\${APP_FOLDER}"
BrandingText "Vesper Client"
SetCompressor zlib
Icon "Vesper.ico"
UninstallIcon "Vesper.ico"
VIProductVersion "${VERSION}.0.0"
VIAddVersionKey /LANG=1033 "ProductName" "${APP_NAME}"
VIAddVersionKey /LANG=1033 "FileDescription" "Vesper Launcher Setup"
VIAddVersionKey /LANG=1033 "FileVersion" "${VERSION}"
VIAddVersionKey /LANG=1033 "LegalCopyright" "Vesper Client"
!define MUI_ICON "Vesper.ico"
!define MUI_UNICON "Vesper.ico"
!define MUI_WELCOMEFINISHPAGE_BITMAP "Wizard.bmp"
!include "nsDialogs.nsh"
!define SURFACE 0x191522
!define FOREGROUND 0xF9F2FF
!define MUTED 0xDDD0E8
Var FolderField
Var InstallButton
Var BannerHandle
Var InstalledText

ShowInstDetails nevershow
Page custom SetupPage
!define MUI_INSTFILESPAGE_PROGRESSBAR smooth
!define MUI_HEADER_TEXT "Installing Vesper Launcher"
!define MUI_HEADER_SUBTEXT "Copying the launcher, resource packs, and desktop shortcut."
!insertmacro MUI_PAGE_INSTFILES
!define MUI_FINISHPAGE_RUN "$INSTDIR\VesperLauncher.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Open Vesper Launcher"
!define MUI_FINISHPAGE_TITLE "Vesper is ready"
!define MUI_FINISHPAGE_TEXT "Select Finish to open the launcher. Your profiles are available from the sidebar."
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"
Function SetupPage
 InitPluginsDir
 File /oname=$PLUGINSDIR\banner.bmp "SetupBanner.bmp"
 nsDialogs::Create 1044
 Pop $0
 ${If} $0 == error
   Abort
 ${EndIf}
 SetCtlColors $0 ${FOREGROUND} ${SURFACE}
 GetDlgItem $InstallButton $HWNDPARENT 1
 ${NSD_CreateBitmap} 0 0 100% 54u ""
 Pop $1
 ${NSD_SetStretchedImage} $1 "$PLUGINSDIR\banner.bmp" $BannerHandle
 ${NSD_CreateLabel} 10% 61u 84% 20u "${APP_NAME}"
 Pop $1
 CreateFont $2 "Segoe UI" 17 700
 SendMessage $1 ${WM_SETFONT} $2 1
 SetCtlColors $1 ${FOREGROUND} ${SURFACE}
 ${NSD_CreateLabel} 10% 84u 84% 15u "$InstalledText"
 Pop $1
 SetCtlColors $1 ${MUTED} ${SURFACE}
 ${NSD_CreateLabel} 10% 109u 80% 12u "Install location"
 Pop $1
 SetCtlColors $1 ${FOREGROUND} ${SURFACE}
 ${NSD_CreateText} 10% 124u 62% 15u "$INSTDIR"
 Pop $FolderField
 SendMessage $FolderField ${EM_SETREADONLY} 1 0
 SetCtlColors $FolderField ${FOREGROUND} 0x312A3C
 !ifdef PREVIEW_ID
 EnableWindow $FolderField 0
 SendMessage $InstallButton ${WM_SETTEXT} 0 "STR:Update"
 !else
 ${NSD_CreateButton} 74% 123u 16% 17u "Change…"
 Pop $1
 ${NSD_OnClick} $1 PickFolder
 !endif
 ${NSD_CreateLabel} 10% 152u 83% 18u "Vesper ${VERSION}  ·  Windows x64"
 Pop $1
 SetCtlColors $1 ${MUTED} ${SURFACE}
 !ifndef PREVIEW_ID
 IfFileExists "$INSTDIR\VesperLauncher.exe" 0 +3
 SendMessage $InstallButton ${WM_SETTEXT} 0 "STR:Update"
 Goto +2
 SendMessage $InstallButton ${WM_SETTEXT} 0 "STR:Install"
 !endif
 nsDialogs::Show
 ${NSD_FreeImage} $BannerHandle
FunctionEnd
!ifndef PREVIEW_ID
Function PickFolder
 nsDialogs::SelectFolderDialog "Choose the Vesper Launcher install folder" "$INSTDIR"
 Pop $0
 ${If} $0 != error
 ${AndIf} $0 != ""
   StrCpy $INSTDIR $0
   ${NSD_SetText} $FolderField "$INSTDIR"
   IfFileExists "$INSTDIR\VesperLauncher.exe" 0 +3
   SendMessage $InstallButton ${WM_SETTEXT} 0 "STR:Update"
   Goto +2
   SendMessage $InstallButton ${WM_SETTEXT} 0 "STR:Install"
 ${EndIf}
FunctionEnd
!endif
Function .onInit
 Call FindInstallation
 !ifdef PREVIEW_ID
 ${If} $Registration == ""
  MessageBox MB_ICONSTOP "No installed Vesper launcher was found. Install the full Windows launcher first."
  Abort
 ${EndIf}
 StrCpy $InstalledText "Update this launcher to the Vesper ${VERSION} preview. Your profiles, accounts and worlds stay as they are. Close Vesper and Minecraft first."
 !else
 ${If} $Registration == ""
  StrCpy $Registration "VesperLauncher"
  StrCpy $Shortcut "${APP_NAME}"
  StrCpy $InstalledText "Install Vesper ${VERSION} for Windows."
 ${Else}
  StrCpy $InstalledText "Update your installed Vesper Launcher to Vesper ${VERSION}."
 ${EndIf}
 !endif
 ${IfNot} ${RunningX64}
  MessageBox MB_ICONSTOP "Vesper Launcher requires 64-bit Windows."
  Abort
 ${EndIf}
FunctionEnd
Section "Vesper Launcher"
 SetShellVarContext current
 !ifdef PREVIEW_ID
 ReadRegStr $0 HKCU "${UNINSTALL_KEY}" "InstallLocation"
 StrCmp $0 $INSTDIR +3
 MessageBox MB_ICONSTOP "Vesper's installation changed. Start the updater again."
 Abort
 !endif
 SetOutPath "$INSTDIR"
 SetOverwrite on
 File "..\VesperLauncher.exe"
 File /oname=Vesper.ico "Vesper.ico"
 File "Source.zip"
 !ifndef PREVIEW_ID
 File "../resources/Photo-Credits.txt"
 SetOutPath "$INSTDIR\runtime"
 File /r "runtime-input/*"
 !include "fabric-mappings.nsh"
 SetOutPath "$INSTDIR\packs"
 File "../../upload/BSL_v7.1.04.1.zip"
 File "../../upload/Berserk-Mace.zip"
 File "../../upload/Blue_Edit_Texture_Pack.zip"
 File "../../upload/Frixion's White Rose Pack.zip"
 File "../../upload/Fullbright-UB-1.21 fub-6.0.zip"
 File "../../upload/Gold_Edit_Texture_Pack.zip"
 File "../../upload/InfusePack.zip"
 File "../../upload/Orange_Edit_Texture_Pack.zip"
 File "../../upload/PigPurp.zip"
 File "../../upload/PigPurp_Dark_Violet_Trims.zip"
 File "../../upload/Pink_Edit_Texture_Pack.zip"
 File "../../upload/Re-Zero-Totem-Sound-v1.21.9.zip"
 File "../../upload/Red_Edit_Muted_Vanilla_Wood.zip"
 File "../../upload/Red_Edit_Texture_Pack.zip"
 File "../../upload/Transparent Fog v3.zip"
 File "../../upload/TrimSMP-S2.zip"
 File "../../upload/White_Edit_Texture_Pack.zip"
 File "../../upload/reimagined_incendium_textures-v1.1.zip"
 File "../../upload/tgk @wend_rp.zip"
 SetOutPath "$INSTDIR"
 !endif
 WriteUninstaller "$INSTDIR\Uninstall.exe"
 !ifdef PREVIEW_ID
 IfFileExists "$DESKTOP\$Shortcut.lnk" 0 +2
 !endif
 CreateShortcut "$DESKTOP\$Shortcut.lnk" "$INSTDIR\VesperLauncher.exe" "" "$INSTDIR\Vesper.ico" 0
 !ifdef PREVIEW_ID
 IfFileExists "$SMPROGRAMS\$Shortcut.lnk" 0 +2
 !endif
 CreateShortcut "$SMPROGRAMS\$Shortcut.lnk" "$INSTDIR\VesperLauncher.exe" "" "$INSTDIR\Vesper.ico" 0
 !ifdef PREVIEW_ID
 WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayVersion" "${VERSION} Preview"
 !else
 WriteRegStr HKCU "${UNINSTALL_KEY}" "InstallLocation" "$INSTDIR"
 WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayName" "${APP_NAME}"
 WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayVersion" "${VERSION}"
 !endif
 WriteRegStr HKCU "${UNINSTALL_KEY}" "DisplayIcon" "$INSTDIR\Vesper.ico"
 WriteRegStr HKCU "${UNINSTALL_KEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
 StrCmp $Registration "VesperLauncher" +4
 ReadRegStr $0 HKCU "${UNINSTALL_KEY}" "InstallLocation"
 StrCmp $0 $INSTDIR 0 +2
 Delete "$INSTDIR\SonderLauncher.exe"
SectionEnd
Function un.onInit
 Call un.FindInstallation
 ${If} $Registration == ""
  MessageBox MB_ICONSTOP "This folder is no longer the registered Vesper installation."
  Abort
 ${EndIf}
FunctionEnd
Section "Uninstall"
 SetShellVarContext current
 Delete "$DESKTOP\$Shortcut.lnk"
 Delete "$SMPROGRAMS\$Shortcut.lnk"
 !include "remove-runtime.nsh"
 Delete "$INSTDIR\VesperLauncher.exe"
 Delete "$INSTDIR\Vesper.ico"
 Delete "$INSTDIR\Source.zip"
 Delete "$INSTDIR\Photo-Credits.txt"
 Delete "$INSTDIR\packs\BSL_v7.1.04.1.zip"
 Delete "$INSTDIR\packs\Berserk-Mace.zip"
 Delete "$INSTDIR\packs\Blue_Edit_Texture_Pack.zip"
 Delete "$INSTDIR\packs\Frixion's White Rose Pack.zip"
 Delete "$INSTDIR\packs\Fullbright-UB-1.21 fub-6.0.zip"
 Delete "$INSTDIR\packs\Gold_Edit_Texture_Pack.zip"
 Delete "$INSTDIR\packs\InfusePack.zip"
 Delete "$INSTDIR\packs\Orange_Edit_Texture_Pack.zip"
 Delete "$INSTDIR\packs\PigPurp.zip"
 Delete "$INSTDIR\packs\PigPurp_Dark_Violet_Trims.zip"
 Delete "$INSTDIR\packs\Pink_Edit_Texture_Pack.zip"
 Delete "$INSTDIR\packs\Re-Zero-Totem-Sound-v1.21.9.zip"
 Delete "$INSTDIR\packs\Red_Edit_Muted_Vanilla_Wood.zip"
 Delete "$INSTDIR\packs\Red_Edit_Texture_Pack.zip"
 Delete "$INSTDIR\packs\Transparent Fog v3.zip"
 Delete "$INSTDIR\packs\TrimSMP-S2.zip"
 Delete "$INSTDIR\packs\White_Edit_Texture_Pack.zip"
 Delete "$INSTDIR\packs\reimagined_incendium_textures-v1.1.zip"
 Delete "$INSTDIR\packs\tgk @wend_rp.zip"
 RMDir "$INSTDIR\packs"
 Delete "$INSTDIR\Uninstall.exe"
 RMDir "$INSTDIR"
 DeleteRegKey HKCU "${UNINSTALL_KEY}"
SectionEnd
