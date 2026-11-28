#!/bin/bash
# 一次性初始化云电脑（Ubuntu 22.04 / 2C4G）的 Android 编译链
# 用法：bash scripts/setup-cloud-build.sh
set -euo pipefail
SDK="$HOME/android-sdk"; OPT="$HOME/opt"; mkdir -p "$SDK" "$OPT"

# 1) JDK 21（apt 里没有 21，直接取 Temurin）
if [ ! -d "$OPT/jdk-21.0.13.1+2" ]; then
  curl -sL "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse" -o /tmp/jdk21.tar.gz
  tar -xzf /tmp/jdk21.tar.gz -C "$OPT"
fi

# 2) 用系统 CA 生成 JDK truststore（云电脑 TLS 中间人，否则 Gradle/依赖全部 PKIX 失败）
if [ ! -f "$OPT/truststore.p12" ]; then
  python3 - <<'PY'
import re,os
s=open('/etc/ssl/certs/ca-certificates.crt').read()
os.makedirs('/tmp/ca',exist_ok=True)
for i,c in enumerate(re.findall(r'-----BEGIN CERTIFICATE-----.*?-----END CERTIFICATE-----',s,re.S)):
    open(f'/tmp/ca/c{i}.pem','w').write(c+'\n')
PY
  for f in /tmp/ca/*.pem; do
    "$OPT/jdk-21.0.13.1+2/bin/keytool" -importcert -noprompt -keystore "$OPT/truststore.p12" \
      -storetype PKCS12 -storepass changeit -alias "ca$(basename "$f" .pem)" -file "$f" >/dev/null 2>&1
  done
fi

# 3) cmdline-tools（sdkmanager 的 Java 网络不通，包体下面直接用 curl 下）
if [ ! -d "$SDK/cmdline-tools/latest" ]; then
  mkdir -p "$SDK/cmdline-tools"; cd "$SDK/cmdline-tools"
  curl -sL -o cl.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
  unzip -q cl.zip && mv cmdline-tools latest
fi

# 4) platform-37.1 / build-tools 36.0.0 / platform-tools —— 直接解开，绕开 sdkmanager
cd /tmp
[ -d "$SDK/platforms/android-37.1" ] || { curl -sL -o p.zip https://dl.google.com/android/repository/platform-37.1_r01.zip; unzip -q -o p.zip -d "$SDK/platforms"; }
[ -d "$SDK/build-tools/36.0.0" ] || { curl -sL -o bt.zip https://dl.google.com/android/repository/build-tools_r36_linux.zip; unzip -q -o bt.zip -d /tmp/bt36; mv /tmp/bt36/* "$SDK/build-tools/36.0.0"; }
[ -d "$SDK/platform-tools" ] && [ -n "$(ls -A "$SDK/platform-tools" 2>/dev/null)" ] || { curl -sL -o pt.zip https://dl.google.com/android/repository/platform-tools_r37.0.3-linux.zip; unzip -q -o pt.zip -d /tmp/pt; mkdir -p "$SDK/platform-tools"; mv /tmp/pt/platform-tools/* "$SDK/platform-tools/"; }

# 5) license 文件（Gradle 只校验哈希是否存在）
mkdir -p "$SDK/licenses"
printf '\nd56f5187479451eabf01fb78af6dfcb131a6481e\n24333f8a63b6825ea9c5514f83c2829b004d1fee\nd975f751698a77b662f1254ddbeed3901e976f5a\n' > "$SDK/licenses/android-sdk-license"
printf '\n8933bad161af4178b1185d1a37fbf41ea5269c55\nd56f5187479451eabf01fb78af6dfcb131a6481e\n' > "$SDK/licenses/android-sdk-preview-license"

echo "sdk.dir=$SDK" > "$(dirname "$0")/../local.properties"
echo "OK. 下一步：bash scripts/build-local.sh"
