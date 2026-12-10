; OryvexPulse Modern Windows Installer (Inno Setup 6)
#ifndef VERSION
  #define VERSION "1.0.0"
#endif
#ifndef SOURCE_DIR
  #define SOURCE_DIR "..\..\stage\OryvexPulse-windows-x64"
#endif
#ifndef OUT_DIR
  #define OUT_DIR "..\..\dist"
#endif
#ifndef OUT_BASE
  #define OUT_BASE "OryvexPulse-Setup-" + VERSION + "-x64"
#endif

[Setup]
AppId={{C9A4E21B-7D38-4F92-8B15-3E6A90D4F7C1}
AppName=OryvexPulse
AppVersion={#VERSION}
AppVerName=OryvexPulse {#VERSION}
AppPublisher=Oryvex
AppPublisherURL=https://github.com/TernuxPJ/OryvexPulse
AppSupportURL=https://github.com/TernuxPJ/OryvexPulse/issues
AppUpdatesURL=https://github.com/TernuxPJ/OryvexPulse/releases
DefaultDirName={autopf}\OryvexPulse
DefaultGroupName=OryvexPulse
UsePreviousAppDir=yes
DisableWelcomePage=no
DisableDirPage=no
DisableReadyPage=no
DisableFinishedPage=no
DisableProgramGroupPage=yes
PrivilegesRequired=admin
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir={#OUT_DIR}
OutputBaseFilename={#OUT_BASE}
SetupIconFile=assets\app.ico
UninstallDisplayIcon={app}\oryvexpulse.ico
WizardStyle=modern
WizardResizable=yes
WizardImageStretch=yes
WizardImageFile=assets\inno-welcome.bmp
WizardSmallImageFile=assets\inno-small.bmp
Compression=lzma2/max
SolidCompression=yes
CloseApplications=force
CloseApplicationsFilter=*.exe
RestartApplications=no
ChangesEnvironment=no
MinVersion=10.0

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "Create a &Desktop shortcut"; GroupDescription: "Additional shortcuts:"
Name: "defenderexcl"; Description: "Add Windows Defender exclusion for OryvexPulse core binaries (recommended)"; GroupDescription: "Performance & Compatibility:"

[Files]
Source: "{#SOURCE_DIR}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "assets\app.ico"; DestDir: "{app}"; DestName: "oryvexpulse.ico"; Flags: ignoreversion

[Icons]
Name: "{autoprograms}\OryvexPulse"; Filename: "{app}\oryvexpulse.exe"; IconFilename: "{app}\oryvexpulse.ico"
Name: "{autodesktop}\OryvexPulse"; Filename: "{app}\oryvexpulse.exe"; IconFilename: "{app}\oryvexpulse.ico"; Tasks: desktopicon

[Run]
Filename: "powershell.exe"; Parameters: "-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -Command ""try {{ Add-MpPreference -ExclusionPath '{app}' -ErrorAction SilentlyContinue }} catch {{}}"""; Flags: runhidden waituntilterminated; Tasks: defenderexcl
Filename: "{app}\oryvexpulse.exe"; Description: "Launch OryvexPulse"; Flags: nowait postinstall skipifsilent runascurrentuser

[UninstallRun]
Filename: "taskkill.exe"; Parameters: "/F /IM oryvexpulse.exe /IM oryvex-core.exe /IM psiphon-tunnel-core.exe /IM lyrebird.exe"; Flags: runhidden; RunOnceId: "KillOryvexPulseOnUninstall"

[Code]
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  ResultCode: Integer;
begin
  // Stop any running app or core processes so in-place upgrades overwrite files cleanly
  // without requiring the user to uninstall the previous version.
  Exec(ExpandConstant('{sys}\taskkill.exe'), '/F /IM oryvexpulse.exe /IM oryvex-core.exe /IM psiphon-tunnel-core.exe /IM lyrebird.exe', '', SW_HIDE, ewWaitUntilTerminated, ResultCode);
  Sleep(400);
  Result := '';
end;
