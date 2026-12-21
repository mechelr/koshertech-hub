@echo off
setlocal
cd /d "%~dp0"
title KosherTech OS - stage 1 (Jelly Star LineageOS base)
echo.
echo ===== Stage 1: the Jelly Star LineageOS base (release 20261212) =====
echo.

set FB=fastboot
set ADB=adb
if exist "%~dp0..\fastboot.exe" set FB="%~dp0..\fastboot.exe"
if exist "%~dp0..\adb.exe" set ADB="%~dp0..\adb.exe"
if exist "%~dp0fastboot.exe" set FB="%~dp0fastboot.exe"
if exist "%~dp0adb.exe" set ADB="%~dp0adb.exe"
%FB% --version >nul 2>nul
if errorlevel 1 (
  echo Could not find fastboot. Put this folder INSIDE your platform-tools folder and run it again.
  goto fail
)

set Z=lineage-24.0-20261212-UNOFFICIAL-jellystar-signed.zip
for %%f in (boot.img vendor_boot.img dtbo.img vbmeta.img %Z%) do (
  if not exist "%%f" (
    echo Missing %%f - download it into this folder first.
    goto fail
  )
)

echo Checking the phone...
%FB% getvar is-userspace 2>&1 | findstr /i /c:"is-userspace: no" >nul
if errorlevel 1 (
  echo The phone is not on the bootloader "FASTBOOT" screen. See the steps, then run this again.
  goto fail
)
%FB% getvar unlocked 2>&1 | findstr /i /c:"unlocked: yes" >nul
if errorlevel 1 (
  echo The bootloader is locked. Unlock it first (see the steps^), then run this again.
  goto fail
)

echo.
echo Writing the LineageOS start-up files. Do not unplug the phone.
%FB% flash boot boot.img || goto fail
%FB% flash vendor_boot vendor_boot.img || goto fail
%FB% flash dtbo dtbo.img || goto fail
%FB% flash vbmeta vbmeta.img || goto fail
%FB% reboot recovery

echo.
echo ------------------------------------------------------------
echo The phone is starting Lineage Recovery. On the PHONE:
echo   1. Factory reset  -^>  Format data/factory reset  -^>  Format data
echo   2. Go back, then: Apply update  -^>  Apply from ADB
echo When the phone says it is waiting for ADB, press any key here.
echo ------------------------------------------------------------
pause
%ADB% sideload %Z%
echo.
echo ------------------------------------------------------------
echo If the phone asks "reboot to recovery now?" choose NO.
echo Then choose: Reboot system now.
echo The first start takes a few minutes. Let LineageOS start, then wait 10 minutes.
echo ------------------------------------------------------------
pause
exit /b 0

:fail
echo.
echo Something went wrong. Take a photo of this window and send it.
pause
exit /b 1
