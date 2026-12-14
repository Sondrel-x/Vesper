!define UNINSTALL_ROOT "Software\Microsoft\Windows\CurrentVersion\Uninstall"
Var Registration
Var Shortcut
Var Candidate
Var CandidatePath
Var BestBuild
Var Index

; The uninstaller must only remove the registration for its own folder.
!macro FindInstallation Prefix
Function ${Prefix}FindInstallation
 StrCpy $Registration ""
 StrCpy $BestBuild -1
 StrCpy $Index 0
 StrCpy $Candidate "VesperLauncher"
 Call ${Prefix}ConsiderInstall
 StrCmp $Registration "" 0 done
 StrCpy $Candidate "SonderLauncher"
 Call ${Prefix}ConsiderInstall
 StrCmp $Registration "" 0 done
 !ifdef PREVIEW_ID
 loop:
 EnumRegKey $Candidate HKCU "${UNINSTALL_ROOT}" $Index
 StrCmp $Candidate "" done
 IntOp $Index $Index + 1
 StrCpy $0 $Candidate 18
 StrCmp $0 "VesperPreview-2.1-" 0 loop
 Call ${Prefix}ConsiderInstall
 Goto loop
 !endif
 done:
FunctionEnd

Function ${Prefix}ConsiderInstall
 ReadRegStr $CandidatePath HKCU "${UNINSTALL_ROOT}\$Candidate" "InstallLocation"
 StrCmp $CandidatePath "" skip
 !if "${Prefix}" == "un."
  StrCmp $CandidatePath $INSTDIR 0 skip
 !else
  IfFileExists "$CandidatePath\Uninstall.exe" 0 skip
  IfFileExists "$CandidatePath\runtime\bin\javaw.exe" 0 skip
  IfFileExists "$CandidatePath\VesperLauncher.exe" found
  IfFileExists "$CandidatePath\SonderLauncher.exe" 0 skip
 found:
 !endif
 StrCmp $Candidate "VesperLauncher" main
 StrCmp $Candidate "SonderLauncher" main
 StrCpy $1 $Candidate "" 18
 IntFmt $2 "%d" $1
 StrCmp $1 $2 0 skip
 IntCmp $1 $BestBuild skip skip
 StrCpy $BestBuild $1
 StrCpy $Shortcut "Vesper Preview 2.1-$1"
 Goto use
 main:
 StrCpy $Shortcut "Vesper Launcher"
 use:
 StrCpy $Registration "$Candidate"
 StrCpy $INSTDIR "$CandidatePath"
 skip:
FunctionEnd
!macroend
!insertmacro FindInstallation ""
!insertmacro FindInstallation "un."
