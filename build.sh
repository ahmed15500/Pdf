#!/bin/bash
set -e
export JAVA_HOME=$HOME/workspace/tools/jdk17
export PATH=$JAVA_HOME/bin:$PATH
SDK=$HOME/workspace/tools/android-sdk
BT=$SDK/build-tools/android-14
AJ=$SDK/platforms/android-34/android.jar
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/res build/gen build/classes build/dex
$BT/aapt2 compile --dir app/src/main/res -o build/res.zip
$BT/aapt2 link -o build/base.apk -I $AJ --manifest app/src/main/AndroidManifest.xml --java build/gen build/res.zip
find app/src/main/java build/gen -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 17 -target 17 -cp $AJ -d build/classes @build/sources.txt
$BT/d8 --lib $AJ --output build/dex $(find build/classes -name '*.class')
cd build && zip -q base.apk -j dex/classes.dex && cd ..
$BT/zipalign -f 4 build/base.apk build/aligned.apk
if [ ! -f signing/paperbat.jks ]; then mkdir -p signing; keytool -genkeypair -keystore signing/paperbat.jks -alias paperbat -keyalg RSA -keysize 2048 -validity 10000 -storepass paperbat-local -keypass paperbat-local -dname "CN=Paperbat, O=Ahmed Bahrawy, C=EG"; fi
$BT/apksigner sign --ks signing/paperbat.jks --ks-pass pass:paperbat-local --key-pass pass:paperbat-local --out Paperbat-v1.apk build/aligned.apk
cp Paperbat-v1.apk Paperbat.apk
$BT/apksigner verify --verbose Paperbat-v1.apk
$BT/aapt dump badging Paperbat-v1.apk | head -5
ls -lh Paperbat-v1.apk
