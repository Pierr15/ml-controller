; Pemasang ML Controller untuk Windows. Dijalankan oleh ../build.mjs, yang mengisi Version dan Source.

#ifndef Version
  #error Jalankan lewat build.mjs
#endif
#define AppGuid "{B3C0B8D7-6E0B-4B7E-9C52-6E1D1C0F4A65}"

[Setup]
AppId={{#AppGuid}
AppName=ML Controller
AppVersion={#Version}
AppVerName=ML Controller {#Version}
AppPublisher=Pierr
AppPublisherURL=https://github.com/Pierr15/ml-controller
AppSupportURL=https://github.com/Pierr15/ml-controller
VersionInfoVersion={#Version}
DefaultDirName={autopf}\ML Controller
DisableProgramGroupPage=yes
DisableDirPage=yes
DisableWelcomePage=no
; Administrator diperlukan untuk izin Windows Firewall, supaya HP bisa tersambung lewat WiFi dan USB tethering.
PrivilegesRequired=admin
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
; .NET Framework 4.8 baru ikut di Windows sejak Windows 10 versi 1903.
MinVersion=10.0.18362
OutputBaseFilename=ML-Controller-{#Version}
SetupIconFile=..\icon\ml-controller.ico
UninstallDisplayIcon={app}\ML Controller.exe
UninstallDisplayName=ML Controller
WizardStyle=modern
WizardSmallImageFile=..\icon\komet.png
Compression=lzma2/max
SolidCompression=yes
; Yang dihapus di folder pemakai hanya pengaturan aplikasi ini sendiri, lihat [UninstallDelete].
UsedUserAreasWarning=no
; Selalu tanya bahasanya, dan bawaannya Inggris, juga di Windows berbahasa Indonesia. Saat memperbarui, bawaannya
; bahasa yang dipilih waktu memasang.
ShowLanguageDialog=yes
LanguageDetectionMethod=none

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"
Name: "indonesian"; MessagesFile: "Indonesian.isl"

[Messages]
indonesian.WelcomeLabel1=Pasang ML Controller
indonesian.WelcomeLabel2=[name/ver] akan dipasang di komputer ini.
indonesian.WizardReady=Siap memasang
indonesian.ReadyLabel1=ML Controller siap dipasang di komputer ini.
indonesian.FinishedHeadingLabel=ML Controller sudah terpasang
indonesian.FinishedLabelNoIcons=Colok HP, lalu buka Pasang ke HP di aplikasinya.
indonesian.FinishedLabel=Colok HP, lalu buka Pasang ke HP di aplikasinya.
english.WelcomeLabel1=Install ML Controller
english.WelcomeLabel2=This will install [name/ver] on this computer.
english.FinishedHeadingLabel=ML Controller is installed
english.FinishedLabelNoIcons=Plug in your phone, then open "Pasang ke HP" in the app to install it on your phone.
english.FinishedLabel=Plug in your phone, then open "Pasang ke HP" in the app to install it on your phone.

[CustomMessages]
english.DesktopIcon=Create a desktop icon
english.Firewall=Allowing your phone through Windows Firewall...
english.Launch=Open ML Controller
indonesian.DesktopIcon=Buat ikon di desktop
indonesian.Firewall=Mengizinkan HP di Windows Firewall...
indonesian.Launch=Buka ML Controller

; Memperbarui: versi yang terpasang lebih lama. %1 versi yang terpasang, %2 versi di pemasang ini.
english.UpdateWindow=Update - ML Controller
english.UpdateWelcome1=Update ML Controller
english.UpdateWelcome2=This will update ML Controller from version %1 to %2.%n%nYour settings and the button layout on your phone are kept. If ML Controller is still running, it closes by itself.
english.UpdateReady1=Ready to update
english.UpdateReady2=ML Controller %1 will be updated to %2.
english.UpdateReady3=Click Update to continue.
english.UpdateButton=&Update
english.UpdateBusy1=Updating
english.UpdateBusy2=Please wait while ML Controller is updated.
english.UpdateDone1=ML Controller is updated
english.UpdateDone2=This computer now has version %2. Plug in your phone, then open "Pasang ke HP" in the app to update your phone too.
english.UpdateExit=The update is not finished. If you exit now, version %1 stays installed.%n%nExit?
indonesian.UpdateWindow=Perbarui - ML Controller
indonesian.UpdateWelcome1=Perbarui ML Controller
indonesian.UpdateWelcome2=ML Controller akan diperbarui dari versi %1 ke %2.%n%nPengaturan di PC dan susunan tombol di HP tidak hilang. Kalau ML Controller masih menyala, dia akan keluar sendiri.
indonesian.UpdateReady1=Siap memperbarui
indonesian.UpdateReady2=ML Controller %1 akan diperbarui ke %2.
indonesian.UpdateReady3=Klik Perbarui untuk melanjutkan.
indonesian.UpdateButton=&Perbarui
indonesian.UpdateBusy1=Memperbarui
indonesian.UpdateBusy2=Tunggu sampai ML Controller selesai diperbarui.
indonesian.UpdateDone1=ML Controller sudah diperbarui
indonesian.UpdateDone2=Komputer ini sekarang memakai versi %2. Colok HP, lalu buka Pasang ke HP di aplikasinya supaya HP ikut diperbarui.
indonesian.UpdateExit=Pembaruannya belum selesai. Kalau keluar sekarang, versi %1 tetap terpasang.%n%nKeluar?

; Memasang ulang: versi yang terpasang sama, atau malah lebih baru (pesan yang berawalan Older).
english.RepairWindow=Reinstall - ML Controller
english.RepairWelcome1=Reinstall ML Controller
english.OlderWelcome2=A newer version, %1, is already installed. This will replace it with the older version %2.%n%nYour settings and the button layout on your phone are kept. If ML Controller is still running, it closes by itself.
english.OlderReady2=ML Controller %1 will be replaced with the older version %2.
english.RepairWelcome2=Version %1 is already installed. This will install it again, which can help if something stopped working.%n%nYour settings and the button layout on your phone are kept. If ML Controller is still running, it closes by itself.
english.RepairReady1=Ready to reinstall
english.RepairReady2=ML Controller %2 will be installed again.
english.RepairReady3=Click Reinstall to continue.
english.RepairButton=&Reinstall
english.RepairBusy1=Reinstalling
english.RepairBusy2=Please wait while ML Controller is reinstalled.
english.RepairDone1=ML Controller is reinstalled
english.RepairDone2=This computer now has version %2.
english.RepairExit=Reinstalling is not finished. If you exit now, version %1 stays installed.%n%nExit?
indonesian.RepairWindow=Pasang ulang - ML Controller
indonesian.RepairWelcome1=Pasang ulang ML Controller
indonesian.OlderWelcome2=Yang terpasang versi %1, lebih baru dari pemasang ini. Kalau dilanjutkan, versinya mundur ke %2.%n%nPengaturan di PC dan susunan tombol di HP tidak hilang. Kalau ML Controller masih menyala, dia akan keluar sendiri.
indonesian.OlderReady2=ML Controller %1 akan mundur ke versi %2.
indonesian.RepairWelcome2=Versi %1 sudah terpasang, dan akan dipasang sekali lagi. Ini berguna kalau ada yang tidak bekerja.%n%nPengaturan di PC dan susunan tombol di HP tidak hilang. Kalau ML Controller masih menyala, dia akan keluar sendiri.
indonesian.RepairReady1=Siap memasang ulang
indonesian.RepairReady2=ML Controller %2 akan dipasang sekali lagi.
indonesian.RepairReady3=Klik Pasang ulang untuk melanjutkan.
indonesian.RepairButton=&Pasang ulang
indonesian.RepairBusy1=Memasang ulang
indonesian.RepairBusy2=Tunggu sampai ML Controller selesai dipasang ulang.
indonesian.RepairDone1=ML Controller sudah dipasang ulang
indonesian.RepairDone2=Komputer ini sekarang memakai versi %2.
indonesian.RepairExit=Pemasangan ulangnya belum selesai. Kalau keluar sekarang, versi %1 tetap terpasang.%n%nKeluar?

[Tasks]
Name: "desktopicon"; Description: "{cm:DesktopIcon}"

[InstallDelete]
; Berkas versi lama yang sudah tidak dipakai tidak boleh tertinggal.
Type: filesandordirs; Name: "{app}\server"
Type: filesandordirs; Name: "{app}\hp"

[Files]
Source: "{#Source}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\ML Controller"; Filename: "{app}\ML Controller.exe"
Name: "{autodesktop}\ML Controller"; Filename: "{app}\ML Controller.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\ML Controller.exe"; Parameters: "--izinkan-firewall"; StatusMsg: "{cm:Firewall}"
Filename: "{app}\ML Controller.exe"; Description: "{cm:Launch}"; Flags: nowait postinstall skipifsilent runasoriginaluser

[UninstallRun]
Filename: "{app}\ML Controller.exe"; Parameters: "--keluar"; RunOnceId: "Keluar"
Filename: "{app}\ML Controller.exe"; Parameters: "--hapus-firewall"; RunOnceId: "Firewall"

[UninstallDelete]
Type: filesandordirs; Name: "{userappdata}\ML Controller"
Type: filesandordirs; Name: "{localappdata}\ML Controller"

[Code]
var
  { Versi yang sudah terpasang; kosong kalau belum ada. }
  Installed: String;
  { Awalan pesan di [CustomMessages]: Update atau Repair. Kosong berarti pemasangan baru dengan teks bawaan. }
  Mode: String;
  { Yang terpasang lebih baru dari pemasang ini. }
  Older: Boolean;

function InitializeSetup(): Boolean;
var
  Old, New: Int64;
begin
  Result := True;
  if not RegQueryStringValue(HKA, 'Software\Microsoft\Windows\CurrentVersion\Uninstall\{#AppGuid}_is1', 'DisplayVersion', Installed) then
    exit;
  Mode := 'Repair';
  if StrToVersion(Installed, Old) and StrToVersion('{#Version}', New) then
  begin
    if ComparePackedVersion(Old, New) < 0 then
      Mode := 'Update';
    Older := ComparePackedVersion(Old, New) > 0;
  end;
end;

function Say(Name: String): String;
var
  Prefix: String;
begin
  Prefix := Mode;
  if Older and ((Name = 'Welcome2') or (Name = 'Ready2')) then
    Prefix := 'Older';
  Result := FmtMessage(CustomMessage(Prefix + Name), [Installed, '{#Version}']);
end;

procedure InitializeWizard();
begin
  if Mode = '' then
    exit;
  WizardForm.Caption := Say('Window');
  WizardForm.WelcomeLabel1.Caption := Say('Welcome1');
  WizardForm.WelcomeLabel2.Caption := Say('Welcome2');
end;

{ Ikon di desktop sudah dipilih waktu memasang; pilihan itu dipakai lagi. }
function ShouldSkipPage(PageID: Integer): Boolean;
begin
  Result := (PageID = wpSelectTasks) and (Mode <> '');
end;

procedure CurPageChanged(PageID: Integer);
begin
  if Mode = '' then
    exit;
  case PageID of
    wpReady:
      begin
        WizardForm.PageNameLabel.Caption := Say('Ready1');
        WizardForm.PageDescriptionLabel.Caption := Say('Ready2');
        WizardForm.ReadyLabel.Caption := Say('Ready3');
        WizardForm.NextButton.Caption := Say('Button');
      end;
    wpPreparing, wpInstalling:
      begin
        WizardForm.PageNameLabel.Caption := Say('Busy1');
        WizardForm.PageDescriptionLabel.Caption := Say('Busy2');
      end;
    wpFinished:
      begin
        WizardForm.FinishedHeadingLabel.Caption := Say('Done1');
        WizardForm.FinishedLabel.Caption := Say('Done2');
      end;
  end;
end;

{ Pertanyaan bawaannya berkata programnya tidak akan terpasang, padahal versi lamanya masih ada. }
procedure CancelButtonClick(PageID: Integer; var Cancel, Confirm: Boolean);
begin
  if Mode = '' then
    exit;
  Confirm := False;
  Cancel := MsgBox(Say('Exit'), mbConfirmation, MB_YESNO) = IDYES;
end;

{ Aplikasi yang masih menyala di dekat jam memegang berkasnya sendiri. Diminta keluar baik-baik, supaya sentuhan yang
  sedang ditahan di MuMu dilepas dulu. }
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  App: String;
  Code: Integer;
begin
  Result := '';
  App := ExpandConstant('{app}\ML Controller.exe');
  if FileExists(App) then
    Exec(App, '--keluar', '', SW_HIDE, ewWaitUntilTerminated, Code);
end;
