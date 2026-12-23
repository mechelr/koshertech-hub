#!/bin/bash
# Builds KosherTech into the Jelly Star LineageOS images (system, system_ext, product).
# Run as root from the work folder:  customize.sh <repo dir> <build number>
# Expects in the current folder: system.img system_ext.img product.img (raw ext4),
# gapps/ (unzipped MindTheGapps), KosherTechHub.apk/.pkg/.perms, KosherTechSettings.apk/.pkg/.perms
set -euo pipefail
REPO=$1
N=$2
LABEL=u:object_r:system_file:s0

say() { echo; echo "==== $*"; }

# ---------- make the images writable and give them room ----------
prep() {   # image, extra MB
  local img=$1 grow=$2
  local feats
  feats=$(dumpe2fs -h "$img" 2>/dev/null | sed -n 's/^Filesystem features: *//p')
  echo "$img: $(stat -c %s "$img") bytes, features: $feats"
  if echo "$feats" | grep -qw shared_blocks; then
    e2fsck -fy -E unshare_blocks "$img" || { truncate -s +${grow}M "$img"; resize2fs -f "$img"; e2fsck -fy -E unshare_blocks "$img" || true; }
  fi
  if echo "$feats" | grep -qw read-only; then tune2fs -O ^read-only "$img"; fi
  truncate -s +${grow}M "$img"
  e2fsck -fy "$img" || true
  resize2fs "$img"
}
say "Preparing images"
prep system.img 400
prep system_ext.img 150
prep product.img 1500

mkdir -p m_system m_system_ext m_product
mount -o loop,rw system.img m_system
mount -o loop,rw system_ext.img m_system_ext
mount -o loop,rw product.img m_product
trap 'umount m_system m_system_ext m_product 2>/dev/null || true' EXIT

if [ -f m_system/system/build.prop ]; then SYS=m_system/system; else SYS=m_system; fi
EXT=m_system_ext
PROD=m_product
for f in "$SYS/build.prop" "$SYS/framework/framework-res.apk" "$EXT/etc/build.prop" "$PROD/etc/build.prop"; do
  [ -f "$f" ] || { echo "FAIL: missing $f (unexpected image layout)"; exit 1; }
done
echo "system root: $SYS"
df -h m_system m_system_ext m_product

# Copy a folder's contents into a partition with the right owner, modes and SELinux label.
put_tree() {   # src dir, dest dir
  local src=$1 dst=$2
  (cd "$src" && find . -mindepth 1) | while read -r rel; do
    local s="$src/$rel" d="$dst/${rel#./}"
    if [ -d "$s" ]; then
      mkdir -p "$d"; chmod 755 "$d"
    else
      mkdir -p "$(dirname "$d")"; cp -f "$s" "$d"; chmod 644 "$d"
    fi
    chown root:root "$d"
    setfattr -n security.selinux -v "$LABEL" "$d"
  done
}
put_file() {   # src, dest
  mkdir -p "$(dirname "$2")"
  cp -f "$1" "$2"; chmod 644 "$2"; chown root:root "$2"
  setfattr -n security.selinux -v "$LABEL" "$2"
  local dir; dir=$(dirname "$2")
  chmod 755 "$dir"; setfattr -n security.selinux -v "$LABEL" "$dir"
}

list_apps() {
  for p in "$SYS" "$EXT" "$PROD"; do
    for d in app priv-app; do
      if [ -d "$p/$d" ]; then echo "  [${p#m_}/$d] $(ls "$p/$d" | tr '\n' ' ')"; fi
    done
  done
}
say "Apps in the base LineageOS"
list_apps

# ---------- Google Play Services (MindTheGapps), built in ----------
say "Adding Google Play Services"
G=$(find gapps -maxdepth 2 -type d -name system | head -1)
[ -n "$G" ] || { echo "FAIL: no system/ folder in the MindTheGapps zip"; find gapps -maxdepth 3 | head -50; exit 1; }
echo "MindTheGapps tree:"; (cd "$G" && find . -maxdepth 3 -type d | sort | head -80)
# Google's setup wizard and extras we never want
for junk in SetupWizard SetupWizardPrebuilt GoogleSetupWizard Velvet Wellbeing WellbeingPrebuilt AndroidAutoStub AndroidAutoStubPrebuilt GoogleRestore MarkupGoogle MarkupGoogle_v2 GooglePartnerSetup; do
  find "$G" -type d -name "$junk" -prune -exec rm -rf {} + 2>/dev/null || true
done
for top in "$G"/*; do
  name=$(basename "$top")
  case "$name" in
    product)    put_tree "$top" "$PROD" ;;
    system_ext) put_tree "$top" "$EXT" ;;
    *)          if [ -d "$top" ]; then mkdir -p "$SYS/$name"; put_tree "$top" "$SYS/$name"; else put_file "$top" "$SYS/$name"; fi ;;
  esac
done

# ---------- KosherTech apps, built in as privileged system apps ----------
say "Adding KosherTech Hub and KosherTech Settings"
for a in KosherTechHub KosherTechSettings; do
  put_file "$a.apk" "$SYS/priv-app/$a/$a.apk"
done
X=privapp-permissions-koshertech.xml
{
  echo '<?xml version="1.0" encoding="utf-8"?>'
  echo '<permissions>'
  for a in KosherTechHub KosherTechSettings; do
    echo "  <privapp-permissions package=\"$(cat $a.pkg)\">"
    while read -r p; do echo "    <permission name=\"$p\"/>"; done < $a.perms
    echo "  </privapp-permissions>"
  done
  echo '</permissions>'
} > $X
put_file $X "$SYS/etc/permissions/$X"

# Runtime permissions our apps have from the first start (no pop-ups)
RUNTIME="android.permission.CAMERA android.permission.POST_NOTIFICATIONS android.permission.READ_MEDIA_AUDIO
  android.permission.READ_MEDIA_IMAGES android.permission.READ_EXTERNAL_STORAGE android.permission.ACCESS_FINE_LOCATION
  android.permission.ACCESS_COARSE_LOCATION android.permission.BLUETOOTH_CONNECT android.permission.BLUETOOTH_SCAN
  android.permission.READ_PHONE_STATE android.permission.RECORD_AUDIO android.permission.READ_CONTACTS
  android.permission.CALL_PHONE android.permission.READ_CALL_LOG"
D=default-permissions-koshertech.xml
{
  echo '<?xml version="1.0" encoding="utf-8"?>'
  echo '<exceptions>'
  for a in KosherTechHub KosherTechSettings; do
    echo "  <exception package=\"$(cat $a.pkg)\">"
    for p in $RUNTIME; do grep -qx "$p" $a.perms && echo "    <permission name=\"$p\" fixed=\"false\"/>"; done
    echo "  </exception>"
  done
  echo '  <exception package="com.jtech.zemer">'
  echo '    <permission name="android.permission.POST_NOTIFICATIONS" fixed="false"/>'
  echo '    <permission name="android.permission.READ_MEDIA_AUDIO" fixed="false"/>'
  echo '  </exception>'
  echo '</exceptions>'
} > $D
put_file $D "$SYS/etc/default-permissions/$D"

# ---------- Approved apps built into the OS ----------
# Built-in apps count as part of the system, so Android's never-sleep list applies to them (an app installed
# later is ignored by that list). They still update normally; an update keeps them built-in.
say "Adding approved apps (built in)"
put_file "$REPO/zemer.apk" "$PROD/app/Zemer/Zemer.apk"
ls -la "$PROD/app/Zemer"

# ---------- Take out the apps we don't want ----------
say "Removing apps"
REMOVE="Jelly Browser2 Chrome Trebuchet TrebuchetQuickStep Launcher3 Launcher3QuickStep
  Eleven Twelve Music Glimpse Gallery2 Aperture Camera2 Recorder ExactCalculator Etar DeskClock
  Seedvault Updater AudioFX MusicFX SetupWizard SetupWizardPrebuilt GoogleSetupWizard
  Wellbeing WellbeingPrebuilt Velvet AndroidAutoStub AndroidAutoStubPrebuilt PhotoTable LiveWallpapersPicker
  ThemePicker WallpaperPicker2 BasicDreams Profiles EasterEgg HTMLViewer Backgrounds Camelot MarkupGoogle
  MarkupGoogle_v2 ThemesStub GoogleRestore GooglePartnerSetup DeviceAsWebcam DynamicSystemInstallationService
  Tag QuickAccessWallet AccessibilityMenu AvatarPicker PrivateSpace SettingsIntelligence talkback
  FMRadio FmRecordingsProvider ApertureLensLauncher"
# The setup wizard only goes if Android's own "Provision" app is there to finish first-start setup.
if find "$SYS" "$EXT" "$PROD" -maxdepth 2 -type d -name Provision | grep -q .; then
  REMOVE="$REMOVE LineageSetupWizard"
else
  echo "::warning::No Provision app found: keeping LineageSetupWizard so the phone can finish first start"
fi
for name in $REMOVE; do
  for p in "$SYS" "$EXT" "$PROD"; do
    for d in app priv-app; do
      if [ -d "$p/$d/$name" ]; then echo "  removing ${p#m_}/$d/$name"; rm -rf "${p:?}/$d/$name"; fi
    done
  done
done

# Google extras, found by package name (their folder names change between releases)
REMOVE_PKGS="com.google.android.googlequicksearchbox com.google.android.marvin.talkback com.google.android.gm.exchange
  com.google.android.apps.wellbeing com.google.android.setupwizard com.google.android.apps.restore
  com.google.android.partnersetup com.google.android.markup com.google.android.projection.gearhead"
for p in "$SYS" "$EXT" "$PROD"; do
  for apk in "$p"/app/*/*.apk "$p"/priv-app/*/*.apk; do
    [ -f "$apk" ] || continue
    pkg=$("$AAPT2" dump packagename "$apk" 2>/dev/null || true)
    for r in $REMOVE_PKGS; do
      if [ "$pkg" = "$r" ]; then echo "  removing $pkg (${apk#m_})"; rm -rf "$(dirname "$apk")"; fi
    done
  done
done

# ---------- Android's Settings app: only the pieces the phone itself needs stay ----------
say "Hiding Android Settings pages"
SC=koshertech-sysconfig.xml
{
  echo '<?xml version="1.0" encoding="utf-8"?>'
  echo '<config>'
  echo '  <component-override package="com.android.settings">'
  for c in .Settings .homepage.SettingsHomepageActivity .SubSettings .SettingsActivity \
    '.Settings$DevelopmentSettingsDashboardActivity' '.development.DevelopmentSettingsDashboardActivity' \
    '.Settings$MyDeviceInfoActivity' '.Settings$DeviceInfoSettingsActivity' '.Settings$AboutPhoneActivity' \
    '.Settings$WifiSettingsActivity' '.Settings$WifiSettings2Activity' '.Settings$NetworkDashboardActivity' \
    '.Settings$ConnectedDeviceDashboardActivity' '.Settings$BluetoothSettingsActivity' \
    '.Settings$ManageApplicationsActivity' '.Settings$AppDashboardActivity' '.applications.InstalledAppDetails' \
    '.applications.InstalledAppDetailsTop' '.Settings$AccessibilitySettingsActivity' '.Settings$SecurityDashboardActivity' \
    '.Settings$PrivacyDashboardActivity' '.Settings$UserSettingsActivity' '.Settings$SystemDashboardActivity' \
    '.Settings$ResetDashboardActivity' '.Settings$FactoryResetActivity' '.MainClear' '.MasterClear' \
    '.Settings$DateTimeSettingsActivity' '.Settings$DisplaySettingsActivity' '.Settings$SoundSettingsActivity' \
    '.Settings$StorageDashboardActivity' '.Settings$AccountDashboardActivity' '.Settings$NotificationAccessSettingsActivity' \
    '.Settings$ManageExternalSourcesActivity' '.Settings$AppManageExternalSourcesActivity' \
    '.Settings$UsageAccessSettingsActivity' '.Settings$DeviceAdminSettingsActivity' '.DeviceAdminAdd' \
    '.Settings$PowerUsageSummaryActivity' '.Settings$LanguageAndInputSettingsActivity' '.Settings$ApnSettingsActivity' \
    '.network.telephony.MobileNetworkActivity' '.Settings$WebViewAppPickerActivity' '.Settings$ManageDefaultAppsActivity' \
    '.search.SearchActivity' '.Settings$TetherSettingsActivity'; do
    echo "    <component class=\"com.android.settings${c}\" enabled=\"false\"/>"
  done
  echo '  </component-override>'
  # Apps Android never puts to sleep (music keeps playing with the screen off; no battery pop-ups)
  for pkg in com.koshertech.hub com.koshertech.settings com.jtech.zemer fm.jewishmusic.application app.tfs.prod \
             com.anthropic.claude com.shulert; do
    echo "  <allow-in-power-save package=\"$pkg\"/>"
    echo "  <allow-in-data-usage-save package=\"$pkg\"/>"
  done
  # Our apps may use Android's system interfaces (needed for the system-update service)
  echo '  <hidden-api-whitelisted-app package="com.koshertech.hub"/>'
  echo '  <hidden-api-whitelisted-app package="com.koshertech.settings"/>'
  echo '</config>'
} > $SC
put_file $SC "$SYS/etc/sysconfig/$SC"

# ---------- Security rules: the Hub may use Android's update service ----------
# Android only lets Google's own app talk to update_engine. KosherTech OS updates are installed by the
# KosherTech Hub (a privileged system app), so the system_ext security policy allows it too. Changing the
# policy's checksum makes the phone compile the policy at start-up instead of using the prebuilt copy.
say "Security rules for KosherTech system updates"
SE="$EXT/etc/selinux/system_ext_sepolicy.cil"
SESHA="$EXT/etc/selinux/system_ext_sepolicy_and_mapping.sha256"
[ -f "$SE" ] || { echo "FAIL: missing $SE"; exit 1; }
# Android 17 runs privileged apps in versioned domains (priv_app_36, ...): cover every one of them.
PLAT="$SYS/etc/selinux/plat_sepolicy.cil"
DOMS=$(grep -oE '\(type priv_app(_[0-9]+)?\)' "$PLAT" | sed 's/(type //; s/)//' | sort -u)
[ -n "$DOMS" ] || DOMS=priv_app
echo "privileged app domains: $(echo $DOMS)"
echo "; KosherTech: the KosherTech Hub installs KosherTech OS updates through update_engine" >> "$SE"
for d in $DOMS; do
  cat >> "$SE" <<CIL
(allow $d update_engine_service (service_manager (find)))
(allow $d update_engine (binder (call transfer)))
(allow $d update_engine (fd (use)))
(allow update_engine $d (binder (call transfer)))
(allow update_engine $d (fd (use)))
CIL
done
tail -12 "$SE"
if [ -f "$SESHA" ]; then
  echo "old checksum: $(cat "$SESHA")"
  cat "$SE" "$EXT"/etc/selinux/mapping/*.cil 2>/dev/null | sha256sum | cut -d' ' -f1 > sesha.tmp
  cat sesha.tmp > "$SESHA"      # same file, so its label stays
  echo "new checksum: $(cat "$SESHA")"
else
  echo "::warning::no $SESHA (policy is always compiled on the phone)"
fi
getfattr -n security.selinux "$SE" "$SESHA" 2>/dev/null || true

# ---------- System settings ----------
say "System settings (USB debugging locked off, one user)"
KEYS="ro.koshertech.os ro.koshertech.os_build ro.adb.secure ro.secure ro.debuggable persist.sys.usb.config fw.max_users fw.show_multiuserui"
# Edit a file in place WITHOUT losing its SELinux label (sed -i writes a new file, which has none:
# an unlabeled build.prop is enough to stop Android from starting).
edit_keep_label() {   # file, sed expression
  local f=$1 lab
  lab=$(getfattr --only-values -n security.selinux "$f" 2>/dev/null || true)
  [ -n "$lab" ] || lab=$LABEL
  sed -i "$2" "$f"
  chown root:root "$f"; chmod 644 "$f"
  setfattr -n security.selinux -v "$lab" "$f"
}
for f in "$SYS/build.prop" "$SYS/etc/prop.default" "$EXT/etc/build.prop" "$PROD/etc/build.prop"; do
  [ -f "$f" ] || continue
  for k in $KEYS; do edit_keep_label "$f" "/^${k//./\\.}=/d"; done
done
printf '%s\n' "" "# KosherTech OS" \
  "ro.koshertech.os=2" \
  "ro.koshertech.os_build=$N" \
  "ro.adb.secure=1" \
  "ro.secure=1" \
  "ro.debuggable=0" \
  "persist.sys.usb.config=mtp" \
  "fw.max_users=1" \
  "fw.show_multiuserui=0" >> "$SYS/build.prop"
getfattr -n security.selinux "$SYS/build.prop"
tail -12 "$SYS/build.prop"

# ---------- KosherTech update key ----------
say "Update key"
if [ -n "${KT_OTA_KEY:-}" ]; then
  printf '%s\n' "$KT_OTA_KEY" > ota_key.pem
  openssl rsa -in ota_key.pem -pubout -out update-payload-key.pub.pem 2>/dev/null
  # Android's update service trusts /system/etc/security/otacerts.zip FIRST (the key file is only used if that zip is missing),
  # so the base system's certificate must be replaced with ours or every KosherTech update fails with code 26.
  openssl req -new -x509 -key ota_key.pem -sha256 -days 10950 -subj "/CN=KosherTech OS Updates/O=KosherTech" -out kt_ota.x509.pem
  rm -f ota_key.pem
  rm -rf otacerts_tmp && mkdir otacerts_tmp && cp kt_ota.x509.pem otacerts_tmp/koshertech.x509.pem
  (cd otacerts_tmp && rm -f ../otacerts.zip && zip -q -X ../otacerts.zip koshertech.x509.pem)
  echo "base otacerts.zip:"; unzip -l "$SYS/etc/security/otacerts.zip" 2>/dev/null || echo "  (none)"
  put_file otacerts.zip "$SYS/etc/security/otacerts.zip"
  put_file update-payload-key.pub.pem "$SYS/etc/update_engine/update-payload-key.pub.pem"
  # Check: the certificate in the image carries the same public key as the signing key
  a=$(unzip -p "$SYS/etc/security/otacerts.zip" koshertech.x509.pem | openssl x509 -pubkey -noout | openssl pkey -pubin -outform DER | sha256sum)
  b=$(openssl pkey -pubin -in update-payload-key.pub.pem -outform DER | sha256sum)
  [ "$a" = "$b" ] || { echo "::error::otacerts certificate does not match the update key"; exit 1; }
  echo "KosherTech update key + otacerts.zip built in (key check OK)"
else
  echo "::warning::No KT_OTA_KEY secret: this build will not accept KosherTech system updates"
fi

# ---------- KosherTech startup screen ----------
say "Startup screen"
placed=0
for f in "$PROD/media/bootanimation.zip" "$SYS/media/bootanimation.zip" "$EXT/media/bootanimation.zip"; do
  if [ -f "$f" ]; then put_file "$REPO/os/bootanimation.zip" "$f"; echo "  replaced ${f#m_}"; placed=1; fi
done
[ $placed = 1 ] || { put_file "$REPO/os/bootanimation.zip" "$PROD/media/bootanimation.zip"; echo "  added product/media/bootanimation.zip"; }

say "Apps in KosherTech OS"
list_apps
df -h m_system m_system_ext m_product
sync
