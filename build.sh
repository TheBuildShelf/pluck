set -e
J=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
rm -rf build; mkdir -p build/classes
aapt2 compile --dir res -o build/res.zip
aapt2 link -o build/base.apk -I $J --manifest AndroidManifest.xml build/res.zip
javac --release 8 -Xlint:-options -cp $J -d build/classes $(find src -name '*.java')
dalvik-exchange --dex --min-sdk-version=24 --output=build/classes.dex build/classes
(cd build && zip -q base.apk classes.dex)
zipalign -f -p 4 build/base.apk build/aligned.apk
apksigner sign --ks "$PLUCK_KEYSTORE" --ks-pass env:PLUCK_KEYSTORE_PASSWORD --out build/Pluck.apk build/aligned.apk
apksigner verify --print-certs build/Pluck.apk | grep SHA-256
aapt2 dump badging build/Pluck.apk | head -1
