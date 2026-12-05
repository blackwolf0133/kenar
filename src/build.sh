set -e
cd /home/claude/android
AJ=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf out obj && mkdir -p out obj
aapt package -f -M proj/AndroidManifest.xml -S proj/res -A proj/assets -I $AJ -F out/unsigned.apk
javac -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath $AJ -classpath $AJ -d obj proj/src/com/kenar/okuma/*.java
dalvik-exchange --dex --min-sdk-version=24 --output=out/classes.dex obj
(cd out && aapt add -f unsigned.apk classes.dex >/dev/null)
zipalign -f -p 4 out/unsigned.apk out/aligned.apk
[ -f kenar.jks ] || keytool -genkeypair -keystore kenar.jks -alias kenar -keyalg RSA -keysize 2048 -validity 10000 -storepass kenar-okuma -keypass kenar-okuma -dname "CN=Kenar, O=Kenar Okuma, C=TR" >/dev/null 2>&1
apksigner sign --ks kenar.jks --ks-key-alias kenar --ks-pass pass:kenar-okuma --key-pass pass:kenar-okuma --out out/Kenar.apk out/aligned.apk
apksigner verify --verbose out/Kenar.apk | head -6
ls -la out/Kenar.apk
