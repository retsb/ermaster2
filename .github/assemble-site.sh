#!/bin/sh
# Puts the website together in build/site/ (#94): the landing page (site/) with the app icon and the screenshots of the
# manuals, and the web viewer with the sample models under viewer/. Used by pages.yml and by hand, after
# ./gradlew :web:wasmJsBrowserDistribution; look at it with e.g. python3 -m http.server -d build/site.
# site/google*.html proves to the Google Search Console that the site is ours (#95); it has to stay for good.
set -eu
cd "$(git rev-parse --show-toplevel)"
out=build/site
rm -rf "$out"
mkdir -p "$out/assets" "$out/viewer"
cp -r site/. "$out/"
rm -r "$out/examples" # only for the tests
version=$(sed -n 's/^version=//p' gradle.properties | tr -d '\r')
[ -n "$version" ] || { echo "No version in gradle.properties" >&2; exit 1; }
for page in "$out/index.html" "$out/de/index.html"; do
    sed "s/\"@VERSION@\"/\"$version\"/" "$page" > "$page.new"
    mv "$page.new" "$page"
done
cp .github/social-preview.png "$out/"
cp app/icons/ermaster2.svg "$out/assets/logo.svg"
for image in $(find site -name index.html -exec grep -ohE 'assets/[a-z-]+\.(png|gif)' {} + | sort -u); do
    cp "docs/images/${image#assets/}" "$out/assets/"
done
cp -r web/build/dist/wasmJs/productionExecutable/. samples/*.erm2 "$out/viewer/"
# the schemas of other projects the landing page opens (#244), with their licenses
for script in $(grep -ohE 'examples/[a-z0-9]+/[a-z-]+\.sql' site/index.html site/de/index.html | sort -u); do
    mkdir -p "$out/viewer/$(dirname "$script")"
    cp "corpus/public/${script#examples/}" "$out/viewer/$script"
done
cp -r corpus/public/licenses "$out/viewer/examples/"
cp LICENSE "$out/viewer/examples/licenses/Apache-2.0.txt"
