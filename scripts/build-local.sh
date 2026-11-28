#!/bin/bash
# Viki Words —— 云电脑本地出包（GitHub 仅作代码备份，CI 只在手动/打 tag 时跑）
# 依赖见 scripts/setup-cloud-build.sh
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-$HOME/opt/jdk-21.0.13.1+2}"
export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
# 云电脑出网走 TLS 中间人，JDK 自带 cacerts 不认；用系统 CA 生成的 truststore
if [ -f "$HOME/opt/truststore.p12" ]; then
  export JAVA_TOOL_OPTIONS="-Djavax.net.ssl.trustStore=$HOME/opt/truststore.p12 -Djavax.net.ssl.trustStorePassword=changeit -Djavax.net.ssl.TrustStoreType=PKCS12 -Djavax.net.ssl.trustStoreType=PKCS12"
fi
cd "$HERE"
TARGETS="${*:-:AnkiDroid:assembleFullDebug}"
./gradlew $TARGETS --no-daemon \
  -Dorg.gradle.jvmargs="-Xmx2304m -XX:MaxMetaspaceSize=512m" \
  -Pkotlin.compiler.executionStrategy=in-process
echo
echo "APK:"
find AnkiDroid/build/outputs/apk -name "*.apk" -newermt "-30 minutes" -printf "%p  %k KB\n"
