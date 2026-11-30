Unicode true
RequestExecutionLevel user
Name "Vesper Wardrobe Update"
OutFile "Vesper-Wardrobe-Fix-Windows-x64.exe"
InstallDir "$LOCALAPPDATA\Programs\Sonder Launcher"
InstallDirRegKey HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\SonderLauncher" "InstallLocation"
Icon "Vesper.ico"
Page directory
Page instfiles
DirText "Close the Vesper launcher, then choose the folder containing your installed Vesper Wardrobe Preview."
Section
  InitPluginsDir
  SetOutPath "$PLUGINSDIR"
  File "Update.jar"
  File "VesperEntry.exe"
  File "wardrobe-art.zip"
  IfFileExists "$INSTDIR\runtime\bin\java.exe" 0 wrong
  IfFileExists "$INSTDIR\SonderLauncher.exe" 0 wrong
  GetTempFileName $1 "$INSTDIR"
  nsExec::ExecToStack '"$INSTDIR\runtime\bin\java.exe" -jar "$PLUGINSDIR\Update.jar" "$INSTDIR\SonderLauncher.exe" "$PLUGINSDIR\VesperEntry.exe" "$PLUGINSDIR\wardrobe-art.zip" "$1"'
  Pop $0
  Pop $3
  StrCmp $0 "0" ready
  Delete "$1"
  DetailPrint "$3"
  MessageBox MB_OK|MB_ICONSTOP "Could not update the selected launcher.$\r$\n$3"
  Abort
ready:
  System::Call 'kernel32::MoveFileExW(w r1,w "$INSTDIR\SonderLauncher.exe",i 9)i.r0'
  IntCmp $0 0 locked
  DetailPrint "Vesper has been updated. Open your usual desktop shortcut."
  Goto done
locked:
  Delete "$1"
  MessageBox MB_OK|MB_ICONSTOP "Close Vesper and retry. Windows could not replace the launcher."
  Abort
wrong:
  MessageBox MB_OK|MB_ICONSTOP "Select the installed Vesper Wardrobe Preview folder."
  Abort
done:
SectionEnd