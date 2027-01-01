; Installer of Fr. Matta Library: normal program or IIS web site (port and books folder chosen here, once)
#define AppName "Fr. Matta Library"
#define AppTitle "كتابات الأب متى المسكين ومجلة مرقس"
#define Exe "FrMattaLibrary.exe"
#ifndef AppVersion
  #define AppVersion "1.1.0"
#endif

[Setup]
AppId={{6B0F4D2E-8C1A-4F7B-9E3D-5A2C7F1B9D40}
AppName={#AppName}
AppVersion={#AppVersion}
AppVerName={#AppName} {#AppVersion}
AppPublisher=دير القديس أنبا مقار
AppCopyright=حقوق الطبع والإصدار محفوظة — دير القديس أنبا مقار
DefaultDirName={autopf}\FrMattaLibrary
DisableProgramGroupPage=yes
DisableWelcomePage=no
OutputDir=output
OutputBaseFilename=FrMattaLibrary-Setup-{#AppVersion}
SetupIconFile=icon.ico
UninstallDisplayIcon={app}\{#Exe}
UninstallDisplayName={#AppName}
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
PrivilegesRequired=admin
CloseApplications=yes

[Languages]
#if FileExists(CompilerPath + "\Languages\Arabic.isl")
Name: "ar"; MessagesFile: "compiler:Languages\Arabic.isl"
#else
Name: "ar"; MessagesFile: "compiler:Default.isl"
#endif

[Messages]
WelcomeLabel2={#AppTitle}%n%nالإصدار {#AppVersion}%n%nحقوق الطبع والإصدار محفوظة%nدير القديس أنبا مقار

[Tasks]
Name: "desktopicon"; Description: "اختصار على سطح المكتب"; Check: not IsIIS

[Files]
Source: "dist\FrMattaLibrary\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion
Source: "data\library.db"; DestDir: "{app}"; Flags: ignoreversion
Source: "setup-iis.ps1"; DestDir: "{app}"; Flags: ignoreversion

[InstallDelete]
Type: files; Name: "{app}\FrMattaBooksLibrary.exe"
Type: files; Name: "{app}\edition.json"
Type: files; Name: "{autoprograms}\{#AppTitle}.lnk"
Type: files; Name: "{autodesktop}\{#AppTitle}.lnk"

[Icons]
Name: "{autoprograms}\{#AppName}"; Filename: "{app}\{#Exe}"; Check: not IsIIS
Name: "{autodesktop}\{#AppName}"; Filename: "{app}\{#Exe}"; Tasks: desktopicon

[Run]
Filename: "{app}\{#Exe}"; Description: "تشغيل البرنامج الآن"; Flags: nowait postinstall skipifsilent; Check: not IsIIS
Filename: "{code:SiteUrl}"; Description: "فتح موقع المكتبة الآن"; Flags: shellexec nowait postinstall skipifsilent; Check: SiteReady

[UninstallRun]
Filename: "powershell.exe"; Parameters: "-NoProfile -ExecutionPolicy Bypass -File ""{app}\setup-iis.ps1"" -Remove"; Flags: runhidden; RunOnceId: "RemoveSite"

[UninstallDelete]
Type: files; Name: "{app}\config.json"
Type: files; Name: "{app}\web.config"
Type: files; Name: "{app}\iis-setup.log"

[Code]
var
  UsePage, SourcePage, AccessPage: TInputOptionWizardPage;
  FolderPage: TInputDirWizardPage;
  LinkPage, PortPage: TInputQueryWizardPage;
  SiteOk: Boolean;

function IsIIS: Boolean;
begin
  Result := UsePage.Values[1];
end;

function IsLocal: Boolean;
begin
  Result := SourcePage.Values[0];
end;

function SiteReady: Boolean;
begin
  Result := IsIIS and SiteOk;
end;

function SiteHost(Lan: Boolean): String;
begin
  if Lan then Result := GetComputerNameString else Result := '127.0.0.1';
end;

function SiteUrl(Param: String): String;
begin
  Result := 'http://' + SiteHost(AccessPage.Values[1]) + ':' + Trim(PortPage.Values[0]) + '/';
end;

procedure InitializeWizard;
begin
  UsePage := CreateInputOptionPage(wpSelectDir, 'طريقة الاستخدام', 'كيف تريد استخدام المكتبة؟', '', True, False);
  UsePage.Add('برنامج على هذا الكمبيوتر');
  UsePage.Add('موقع IIS تفتحه من المتصفح، ويمكن فتحه من أجهزة الشبكة');
  UsePage.Values[StrToIntDef(GetPreviousData('Use', '0'), 0)] := True;

  SourcePage := CreateInputOptionPage(UsePage.ID, 'مصدر الكتب', 'من أين تُفتح الكتب؟', '', True, False);
  SourcePage.Add('فولدر على هذا الكمبيوتر (بدون إنترنت)');
  SourcePage.Add('رابط جوجل درايف (يُنزَّل الكتاب عند فتحه أول مرة)');
  SourcePage.Values[StrToIntDef(GetPreviousData('Source', '0'), 0)] := True;

  FolderPage := CreateInputDirPage(SourcePage.ID, 'فولدر الكتب', 'اختر فولدر LibraryData',
    'هو الفولدر الذي بداخله «Fr Matta» و«Markos».', False, '');
  FolderPage.Add('');
  FolderPage.Values[0] := GetPreviousData('Folder', 'D:\LibraryData');

  LinkPage := CreateInputQueryPage(SourcePage.ID, 'رابط جوجل درايف', 'الرابط الأصلي محفوظ في البرنامج',
    'اترك الخانة فارغة ثم اضغط التالي، أو الصق رابط فولدر آخر مشارك «لأي شخص لديه الرابط». للرجوع للرابط الأصلي بعد تغييره اكتب 0.');
  LinkPage.Add('رابط جديد (اختياري):', False);

  PortPage := CreateInputQueryPage(FolderPage.ID, 'رقم المنفذ (Port)', 'إعدادات موقع IIS',
    'اكتب رقم المنفذ. سيتأكد البرنامج أنه غير مستخدم عند الضغط على التالي.');
  PortPage.Add('المنفذ:', False);
  PortPage.Values[0] := GetPreviousData('Port', '8090');

  AccessPage := CreateInputOptionPage(PortPage.ID, 'من يفتح الموقع؟', 'إعدادات موقع IIS', '', True, False);
  AccessPage.Add('هذا الكمبيوتر فقط');
  AccessPage.Add('كل أجهزة الشبكة المحلية');
  AccessPage.Values[StrToIntDef(GetPreviousData('Lan', '1'), 1)] := True;
end;

procedure RegisterPreviousData(PreviousDataKey: Integer);
begin
  SetPreviousData(PreviousDataKey, 'Use', IntToStr(UsePage.SelectedValueIndex));
  SetPreviousData(PreviousDataKey, 'Source', IntToStr(SourcePage.SelectedValueIndex));
  SetPreviousData(PreviousDataKey, 'Folder', FolderPage.Values[0]);
  SetPreviousData(PreviousDataKey, 'Port', Trim(PortPage.Values[0]));
  SetPreviousData(PreviousDataKey, 'Lan', IntToStr(AccessPage.SelectedValueIndex));
end;

function ShouldSkipPage(PageID: Integer): Boolean;
begin
  Result := ((PageID = FolderPage.ID) and not IsLocal) or ((PageID = LinkPage.ID) and IsLocal) or
    (((PageID = PortPage.ID) or (PageID = AccessPage.ID)) and not IsIIS);
end;

{ Runs setup-iis.ps1 and returns its exit code }
function RunScript(Script, Args: String): Integer;
begin
  if not Exec('powershell.exe', '-NoProfile -ExecutionPolicy Bypass -File "' + Script + '" ' + Args, '', SW_HIDE,
    ewWaitUntilTerminated, Result) then Result := 1;
end;

function TempScript: String;
begin
  ExtractTemporaryFile('setup-iis.ps1');
  Result := ExpandConstant('{tmp}\setup-iis.ps1');
end;

function NextButtonClick(CurPageID: Integer): Boolean;
var
  P: Integer;
begin
  Result := True;
  if CurPageID = FolderPage.ID then begin
    if not DirExists(AddBackslash(FolderPage.Values[0]) + 'Fr Matta') then begin
      MsgBox('هذا الفولدر لا يحتوي على فولدر «Fr Matta». اختر فولدر LibraryData الصحيح.', mbError, MB_OK);
      Result := False;
    end;
  end else if CurPageID = LinkPage.ID then begin
    if (Trim(LinkPage.Values[0]) <> '') and (Trim(LinkPage.Values[0]) <> '0') and (Pos('/folders/', LinkPage.Values[0]) = 0) then begin
      MsgBox('الرابط غير صحيح. انسخ رابط الفولدر من جوجل درايف كاملًا.', mbError, MB_OK);
      Result := False;
    end;
  end else if CurPageID = PortPage.ID then begin
    P := StrToIntDef(Trim(PortPage.Values[0]), 0);
    if (P < 1) or (P > 65535) then begin
      MsgBox('اكتب رقمًا من 1 إلى 65535.', mbError, MB_OK);
      Result := False;
    end else if RunScript(TempScript, '-CheckPort ' + IntToStr(P)) = 2 then begin
      MsgBox('المنفذ ' + IntToStr(P) + ' مستخدم في برنامج آخر. اختر رقمًا آخر.', mbError, MB_OK);
      Result := False;
    end;
  end;
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Code: Integer;
begin
  Result := '';
  { a running copy keeps its files locked }
  RunScript(TempScript, '-Stop');
  Exec('taskkill.exe', '/F /IM {#Exe}', '', SW_HIDE, ewWaitUntilTerminated, Code);
  Exec('taskkill.exe', '/F /IM FrMattaBooksLibrary.exe', '', SW_HIDE, ewWaitUntilTerminated, Code);
end;

function JsonText(S: String): String;
begin
  StringChangeEx(S, '\', '\\', True);
  StringChangeEx(S, '"', '\"', True);
  Result := '"' + S + '"';
end;

{ Folder id of the link typed by the user; the earlier one if nothing was typed }
function DriveFolder: String;
var
  S, Old: String;
  I: Integer;
  Lines: TArrayOfString;
begin
  S := Trim(LinkPage.Values[0]);
  Result := '';
  if S = '0' then Exit;
  I := Pos('/folders/', S);
  if I > 0 then begin
    S := Copy(S, I + 9, Length(S));
    I := 1;
    while (I <= Length(S)) and (Pos(Copy(S, I, 1), '?/&# ') = 0) do I := I + 1;
    Result := Copy(S, 1, I - 1);
  end else if LoadStringsFromFile(ExpandConstant('{app}\config.json'), Lines) then begin
    for I := 0 to GetArrayLength(Lines) - 1 do
      if Pos('"driveFolder": "', Lines[I]) > 0 then begin
        Old := Copy(Lines[I], Pos('"driveFolder": "', Lines[I]) + 16, 200);
        Result := Copy(Old, 1, Pos('"', Old) - 1);
      end;
  end;
end;

procedure WriteConfig;
var
  Lines: TArrayOfString;
  Mode, Folder: String;
begin
  Folder := DriveFolder;
  if IsLocal then Mode := 'offline' else Mode := 'online';
  SetArrayLength(Lines, 6);
  Lines[0] := '{';
  Lines[1] := '  "mode": ' + JsonText(Mode) + ',';
  if IsLocal then Lines[2] := '  "libraryData": ' + JsonText(FolderPage.Values[0]) + ','
  else Lines[2] := '  "libraryData": "",';
  Lines[3] := '  "driveFolder": ' + JsonText(Folder) + ',';
  Lines[4] := '  "stamp": ' + JsonText(GetDateTimeString('yyyymmddhhnnss', #0, #0));
  Lines[5] := '}';
  SaveStringsToUTF8File(ExpandConstant('{app}\config.json'), Lines, False);
end;

procedure CurStepChanged(CurStep: TSetupStep);
var
  Script, Args, Log: String;
  Code: Integer;
begin
  if CurStep <> ssPostInstall then Exit;
  WriteConfig;
  Script := ExpandConstant('{app}\setup-iis.ps1');
  if not IsIIS then begin
    RunScript(Script, '-Remove');   { IIS was chosen before, a normal program now }
    Exit;
  end;
  WizardForm.StatusLabel.Caption := 'جارٍ إعداد موقع IIS…';
  Log := ExpandConstant('{app}\iis-setup.log');
  DeleteFile(Log);
  Args := '-Install -Port ' + Trim(PortPage.Values[0]) + ' -App "' + RemoveBackslashUnlessRoot(ExpandConstant('{app}')) + '" -Log "' + Log + '"';
  if AccessPage.Values[1] then Args := Args + ' -Lan';
  if IsLocal then Args := Args + ' -LibraryData "' + RemoveBackslashUnlessRoot(FolderPage.Values[0]) + '"';
  Code := RunScript(Script, Args);
  SiteOk := Code = 0;
  if Code = 3 then begin
    if SuppressibleMsgBox('يحتاج IIS إلى إضافة HttpPlatformHandler المجانية من مايكروسوفت.' + #13#10 +
      'ثبّتها ثم شغّل هذا المثبّت مرة أخرى (اختياراتك محفوظة). فتح صفحة التنزيل الآن؟', mbConfirmation, MB_YESNO, IDNO) = IDYES then
      ShellExec('open', 'https://www.iis.net/downloads/microsoft/httpplatformhandler', '', '', SW_SHOW, ewNoWait, Code);
  end else if Code <> 0 then
    SuppressibleMsgBox('تعذّر إعداد موقع IIS. التفاصيل في الملف:' + #13#10 + Log, mbError, MB_OK, IDOK);
end;

procedure CurPageChanged(CurPageID: Integer);
begin
  if (CurPageID = wpFinished) and SiteReady then
    WizardForm.FinishedLabel.Caption := 'تم تثبيت موقع المكتبة، ويعمل تلقائيًا مع ويندوز.' + #13#10#13#10 +
      'عنوان الموقع:' + #13#10 + SiteUrl('') + #13#10#13#10 +
      'لتغيير المنفذ أو فولدر الكتب شغّل هذا المثبّت مرة أخرى.';
end;
