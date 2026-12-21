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
; Also after a silent update, so the agent stopped for it comes back.
Filename: "{app}\StringDeck.exe"; Description: "{cm:LaunchProgram,String Deck}"; Flags: nowait postinstall

[UninstallRun]
; Stop this install's own app and agent (only programs running from its folder) so their files can be removed.
Filename: "{sys}\WindowsPowerShell\v1.0\powershell.exe"; Parameters: "-NoProfile -ExecutionPolicy Bypass -Command ""Get-CimInstance Win32_Process | Where-Object {{ $_.ExecutablePath -like '{app}\*' }} | ForEach-Object {{ Stop-Process -Id $_.ProcessId -Force }"""; Flags: runhidden; RunOnceId: "StopAgent"

[UninstallDelete]
; What the agent made while it ran: its settings (pairing code, paired phones), log and caches.
Type: filesandordirs; Name: "{app}\agent"

[Code]
// An update replaces the agent's Python, which the running agent holds open (it has no window, so Windows'
// "close applications" can't ask it to quit): stop this install's own app and agent first, nothing else.
// Win32_Process gives the full path even to Setup's 32-bit PowerShell, which Get-Process doesn't.
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Code: Integer;
begin
  Result := '';
  Log('Stopping String Deck running from ' + ExpandConstant('{app}'));
  if DirExists(ExpandConstant('{app}')) then
    if not Exec(ExpandConstant('{sys}\WindowsPowerShell\v1.0\powershell.exe'),
      '-NoProfile -ExecutionPolicy Bypass -Command "Get-CimInstance Win32_Process | ' +
      'Where-Object { $_.ExecutablePath -like ''' + ExpandConstant('{app}') + '\*'' } | ' +
      'ForEach-Object { Stop-Process -Id $_.ProcessId -Force }; Start-Sleep -Milliseconds 500"',
      '', SW_HIDE, ewWaitUntilTerminated, Code) then
      Log('Could not run PowerShell: ' + SysErrorMessage(Code))
    else
      Log('Stopped, PowerShell exit code ' + IntToStr(Code));
end;
