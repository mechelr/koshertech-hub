@echo off
setlocal
cd /d "%~dp0"
title KosherTech OS - stage 2 (KosherTech)
echo.
echo ===== KosherTech OS - stage 2 =====
echo.

set FB=fastboot
if exist "%~dp0fastboot.exe" set FB="%~dp0fastboot.exe"
if exist "%~dp0..\fastboot.exe" set FB="%~dp0..\fastboot.exe"
%FB% --version >nul 2>nul
if errorlevel 1 (
  echo Could not find fastboot.
  echo Put this folder INSIDE your platform-tools folder, next to fastboot.exe, and run it again.
  goto fail
)

echo Checking the phone...
%FB% getvar is-userspace 2>&1 | findstr /i /c:"is-userspace: yes" >nul
if errorlevel 1 (
  echo.
  echo The phone is not on the "fastbootd" screen.
  echo In Lineage Recovery choose: Advanced, then Enter fastboot. Then run this again.
  goto fail
)
%FB% getvar snapshot-update-status 2>&1 | findstr /i /c:"merging" /c:"snapshotted" >nul
if not errorlevel 1 (
  echo.
  echo LineageOS is still finishing its own install.
  echo Start LineageOS, leave it on for 10 minutes, then come back to fastbootd and run this again.
  goto fail
)

echo.
echo Installing KosherTech OS. Do not unplug the phone.
echo.
%FB% flash system KosherTechOS-system.img || goto fail
%FB% flash system_ext KosherTechOS-system_ext.img || goto fail
%FB% flash product KosherTechOS-product.img || goto fail
%FB% --disable-verity --disable-verification flash vbmeta KosherTechOS-vbmeta.img || goto fail

echo.
echo Done. The phone now goes to Lineage Recovery.
echo On the phone choose: Factory reset, then Format data/factory reset, then Format data.
echo Then go back and choose: Reboot system now.
%FB% reboot recovery
echo.
pause
exit /b 0

:fail
echo.
echo Something went wrong. Take a photo of this window and send it.
pause
exit /b 1
