#!/bin/sh
# Puts the website together in build/site/ (#94): the landing page (site/) with the app icon and the screenshots of the
# manuals, and the web viewer with the sample models under viewer/. Used by pages.yml and by hand, after
# ./gradlew :web:wasmJsBrowserDistribution; look at it with e.g. python3 -m http.server -d build/site.
set -eu
cd "$(git rev-parse --show-toplevel)"
out=build/site
rm -rf "$out"
mkdir -p "$out/assets" "$out/viewer"
cp -r site/index.html site/app.js site/styles.css site/sitemap.xml site/de "$out/"
version=$(sed -n 's/^version=//p' gradle.properties | tr -d '\r')
[ -n "$version" ] || { echo "No version in gradle.properties" >&2; exit 1; }
for page in "$out/index.html" "$out/de/index.html"; do
    sed "s/\"@VERSION@\"/\"$version\"/" "$page" > "$page.new"
    mv "$page.new" "$page"
done
cp .github/social-preview.png "$out/"
# proves to the Google Search Console that the site is ours (#95); has to stay for good
cp site/google*.html "$out/"
cp app/icons/ermaster2.svg "$out/assets/logo.svg"
for image in $(grep -ohE 'assets/[a-z-]+\.(png|gif)' site/index.html site/de/index.html | sort -u); do
    cp "docs/images/${image#assets/}" "$out/assets/"
done
cp -r web/build/dist/wasmJs/productionExecutable/. samples/*.erm2 "$out/viewer/"
