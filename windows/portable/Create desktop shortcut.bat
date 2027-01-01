@echo off
rem Makes a desktop shortcut to the library, with its icon.
powershell -NoProfile -ExecutionPolicy Bypass -Command "$d='%~dp0'.TrimEnd('\'); $s=(New-Object -ComObject WScript.Shell).CreateShortcut([Environment]::GetFolderPath('Desktop')+'\Fr. Matta Library.lnk'); $s.TargetPath=$d+'\FrMattaLibrary.exe'; $s.WorkingDirectory=$d; $s.IconLocation=$d+'\FrMattaLibrary.exe,0'; $s.Save()"
if errorlevel 1 (echo Could not create the shortcut.) else (echo Shortcut created on the desktop.)
pause
