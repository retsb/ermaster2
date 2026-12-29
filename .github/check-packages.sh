#!/bin/sh
# Do the packages just built on this system open .erm2 files by double click, and does the macOS app have its icon (#5)?
# Do the Linux packages install without a desktop (#207)?
# Looks at the .deb, the .msi and the macOS app in the .dmg; the .exe and most of the .rpm are made from the same settings.
# Reads the packages, installs nothing. Used by the workflows after :app:packageDistributionForCurrentOS.
set -eu
cd "$(git rev-parse --show-toplevel)"
out=app/build/compose/binaries/main
mime=application/x-ermaster2
tmp=$(mktemp -d)
fail() { echo "::error::$1"; exit 1; }

case "$(uname -s)" in
    Linux)
        dpkg-deb -x "$(ls $out/deb/*.deb)" "$tmp"
        desktop=$(find "$tmp" -type f -name 'ermaster2*.desktop')
        cat "$desktop"
        grep -q '^Exec=.*ermaster2 %f$' "$desktop" || fail "The .desktop file does not pass the file on (%f)"
        grep -q "^MimeType=.*$mime" "$desktop" || fail "The .desktop file does not name $mime"
        grep -q 'pattern="\*\.erm2"' "$(find "$tmp" -name '*MimeInfo.xml')" || fail "The MIME type has no pattern *.erm2"
        # without a desktop the xdg tools fail, the installation must not (#207)
        dpkg-deb -e "$(ls $out/deb/*.deb)" "$tmp/control"
        grep -qx 'set +e' "$tmp/control/postinst" || fail "The .deb cannot be installed without a desktop"
        grep -qx 'set +e' "$tmp/control/prerm" || fail "The .deb cannot be removed without a desktop"
        [ "$(rpm -qp --scripts $out/rpm/*.rpm | grep -cx 'set +e')" = 2 ] || fail "The .rpm cannot be installed and removed without a desktop"
        rpm -qp --recommends $out/rpm/*.rpm | grep -q '^libGL' || fail "The .rpm does not name the libraries for drawing"
        ;;
    Darwin)
        hdiutil attach -nobrowse -readonly -mountpoint "$tmp/dmg" "$(ls $out/dmg/*.dmg)" > /dev/null
        trap 'hdiutil detach "$tmp/dmg" > /dev/null || true' EXIT
        app=$(ls -d "$tmp"/dmg/*.app)
        codesign --verify --deep --strict --verbose=2 "$app" || fail "The signature of the app is broken"
        plist="$app/Contents/Info.plist"
        plutil -p "$plist"
        plutil -extract CFBundleDocumentTypes json -o - "$plist" | grep -q '"erm2"' || fail "Info.plist has no document type for erm2"
        icon=$(plutil -extract CFBundleIconFile raw -o - "$plist")
        cmp "$app/Contents/Resources/${icon%.icns}.icns" app/icons/ermaster2.icns || fail "The app does not have the icon of app/icons"
        ;;
    *)
        # the texts of an .msi are stored uncompressed
        grep -aq "$mime" $out/msi/*.msi || fail "The .msi has no association for $mime"
        grep -aqF '"%1"' $out/msi/*.msi || fail "The .msi does not pass the file on (%1)"
        ;;
esac
echo "The packages open .erm2 files."
