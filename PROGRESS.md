# PROGRESS — Fr. Matta Library

Repo: frmatta/frmatta.github.io (moved from danieldobov-maker/FrMatta-Library-App). Site: web/ + pages.yml.

## Now
Version 1.1.0 was released on 1 January 2027 (APK, Setup exe, PC zip). Not yet tried on a real phone or an IIS server. The "FR MATA" Drive folder has only books 02-51 (50 files); the old folder has about 200. Waiting for Father: copy the rest, or let the build take missing books from the old folder.

## Parts
- `VERSION` — the version of everything. Change it to make a new release.
- `app/` — Android (Kotlin, no layout files). Ui.kt = look, DriveSource.kt = Drive folder, ScreenActivity.kt = settings, help, about.
- `windows/server.py` + `windows/web/` — PC program (local web server, opens in the browser; also runs under IIS).
- `windows/installer.iss` + `setup-iis.ps1` — wizard: normal program or IIS site, books folder or Drive, port.
- `windows/portable/` — extra files of the no-install zip.
- `tools/build_index.py` — search index from the Drive folder "FR MATA" (default link).
- `web/` — public website. Not changed in 1.1.0 (Father's choice).
- `.github/workflows/build.yml` — builds all and makes one release. Its run number is the Android versionCode: never rename it.

## Decisions (1.1.0)
- Name "Fr. Matta Library"; icon = the monastery gate on light brown; Naskh font; brown theme and night mode.
- Only the first characters of the Drive link are shown; there is no copy or open button.
- A new Drive folder is matched by sub-folder (Fr Matta, Markos, Fr Matta - About) and file name.
  New books open from the lists; they become searchable after the next build.
- IIS settings only in the installer. To change them, run the installer again. No settings on the site.
- Same signing key always: keystore/release.jks.

## Ideas for later
- Website: larger page number (Google's viewer always starts at page 1).
