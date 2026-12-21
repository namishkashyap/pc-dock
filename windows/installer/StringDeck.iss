; String Deck installer (Inno Setup 6). Built by tools\make-installer.ps1, which passes:
;   /DAppVersion=0.5.0  /DStage=<folder with the published app and agent\ (with its own Python)>  /DOut=<output folder>
; Installs for the current user only (no admin prompt) into %LOCALAPPDATA%\Programs\String Deck,
; where the agent can keep its settings (agent\config.json) and log next to itself.

#ifndef AppVersion
  #define AppVersion "0.0.0"
#endif

[Setup]
AppId={{6E2B8F4A-3C1D-4E7A-9B52-5D0F17C3A8E1}
AppName=String Deck
AppVersion={#AppVersion}
AppVerName=String Deck {#AppVersion}
AppPublisher=String Deck
AppPublisherURL=https://github.com/namishkashyap/string-deck
AppSupportURL=https://github.com/namishkashyap/string-deck/issues
DefaultDirName={localappdata}\Programs\String Deck
DefaultGroupName=String Deck
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.19041
OutputDir={#Out}
OutputBaseFilename=StringDeck-Setup-{#AppVersion}
SetupIconFile={#Stage}\Assets\StringDeck.ico
UninstallDisplayIcon={app}\StringDeck.exe
UninstallDisplayName=String Deck
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
CloseApplications=yes
RestartApplications=no

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
Source: "{#Stage}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\String Deck"; Filename: "{app}\StringDeck.exe"
Name: "{autodesktop}\String Deck"; Filename: "{app}\StringDeck.exe"; Tasks: desktopicon

[Registry]
; "Start the agent with Windows" (a switch in the app) writes this value; uninstalling takes it away.
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: none; ValueName: "String Deck agent"; Flags: uninsdeletevalue

[Run]
Filename: "{app}\StringDeck.exe"; Description: "{cm:LaunchProgram,String Deck}"; Flags: nowait postinstall skipifsilent

[UninstallRun]
; Stop this install's own app and agent (only programs running from its folder) so their files can be removed.
Filename: "{sys}\WindowsPowerShell\v1.0\powershell.exe"; Parameters: "-NoProfile -ExecutionPolicy Bypass -Command ""Get-Process StringDeck,pythonw,python -ErrorAction SilentlyContinue | Where-Object {{ $_.Path -like '{app}\*' }} | Stop-Process -Force"""; Flags: runhidden; RunOnceId: "StopAgent"

[UninstallDelete]
; What the agent made while it ran: its settings (pairing code, paired phones), log and caches.
Type: filesandordirs; Name: "{app}\agent"
