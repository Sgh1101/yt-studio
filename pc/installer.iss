[Setup]
AppId={{7E8C9F2A-4B13-4D6A-9E8F-31C5A72B9011}
AppName=YT Studio
AppVersion=1.3.0
AppPublisher=YT Studio
DefaultDirName={localappdata}\Programs\YT Studio
DefaultGroupName=YT Studio
DisableWelcomePage=yes
DisableDirPage=yes
DisableProgramGroupPage=yes
DisableReadyPage=yes
PrivilegesRequired=lowest
SetupIconFile=yt-studio.ico
UninstallDisplayIcon={app}\YT-Studio.exe
OutputDir=release
OutputBaseFilename=YT-Studio-Setup
Compression=lzma2/fast
SolidCompression=yes
WizardStyle=modern
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible

[Languages]
Name: "korean"; MessagesFile: "compiler:Languages\Korean.isl"
Name: "english"; MessagesFile: "compiler:Default.isl"

[Files]
Source: "dist\YT-Studio\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\YT Studio"; Filename: "{app}\YT-Studio.exe"
Name: "{group}\YT Studio 제거"; Filename: "{uninstallexe}"
Name: "{autodesktop}\YT Studio"; Filename: "{app}\YT-Studio.exe"

[Run]
Filename: "{app}\YT-Studio.exe"; Description: "YT Studio 바로 실행"; Flags: nowait postinstall skipifsilent
