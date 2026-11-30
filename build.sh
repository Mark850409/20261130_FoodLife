#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

sdk_root=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}
if [[ -z "$sdk_root" ]]; then
    echo '請先設定 ANDROID_SDK_ROOT 或 ANDROID_HOME，指向 Android SDK。' >&2
    exit 1
fi
tools_dir="$sdk_root/build-tools/35.0.0"
platform="$sdk_root/platforms/android-35/android.jar"
if [[ ! -r "$platform" || ! -x "$tools_dir/aapt2" || ! -x "$tools_dir/d8" ||
      ! -x "$tools_dir/zipalign" || ! -x "$tools_dir/apksigner" ]]; then
    echo '請用 Android Studio SDK Manager 安裝 Android SDK Platform 35 和 Build-Tools 35.0.0。' >&2
    exit 1
fi
for tool in java keytool curl zip unzip shasum; do
    if ! command -v "$tool" >/dev/null; then
        echo "缺少建置工具 $tool" >&2
        exit 1
    fi
done

mkdir -p build/dependencies
scratch=$(mktemp -d "$PWD/build/.compile.XXXXXX")
trap 'rm -rf -- "$scratch"' EXIT

fetch_dependency() {
    local url=$1 filename=$2 digest=$3
    local cached="$PWD/build/dependencies/$filename"
    if [[ -f "$cached" ]] && printf '%s  %s\n' "$digest" "$cached" | shasum -a 256 -c --status; then
        return
    fi
    curl --fail --silent --show-error --location --retry 2 --connect-timeout 15 "$url" -o "$scratch/$filename"
    printf '%s  %s\n' "$digest" "$scratch/$filename" | shasum -a 256 -c
    mv -- "$scratch/$filename" "$cached"
}

google_maven=https://dl.google.com/dl/android/maven2/com/google/ai/edge/litert
fetch_dependency "$google_maven/litert/1.4.1/litert-1.4.1.aar" litert.aar \
    815ef39f7d40f579adda1c7bcb7ce090685fb286777ffd8283f33202f67da1b4
fetch_dependency "$google_maven/litert-api/1.4.1/litert-api-1.4.1.aar" litert-api.aar \
    ce5f6cc1924f0b9eb0fc339e0d3a3e6c9d041b9deb5e99f800fd6a42150f1875
fetch_dependency https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.39.0/ecj-3.39.0.jar ecj.jar \
    01f5a92ac19bb2b3bf85e295a68f2c73c264369109158b566ce9b490af982948

mkdir -p "$scratch/classes" "$scratch/dex"
unzip -p build/dependencies/litert.aar classes.jar > "$scratch/litert.jar"
unzip -p build/dependencies/litert-api.aar classes.jar > "$scratch/litert-api.jar"
read -r -a abis <<< "${FOODLIFE_ABIS:-arm64-v8a armeabi-v7a}"
for abi in "${abis[@]}"; do
    case "$abi" in
        arm64-v8a|armeabi-v7a|x86|x86_64) ;;
        *) echo "不支援的架構 $abi" >&2; exit 1 ;;
    esac
    mkdir -p "$scratch/lib/$abi"
    unzip -p build/dependencies/litert.aar "jni/$abi/libtensorflowlite_jni.so" > "$scratch/lib/$abi/libtensorflowlite_jni.so"
done

"$tools_dir/aapt2" compile --dir res -o "$scratch/resources.zip"
"$tools_dir/aapt2" link -I "$platform" --manifest AndroidManifest.xml -o "$scratch/unsigned.apk" "$scratch/resources.zip"
java -jar build/dependencies/ecj.jar -proc:none -8 -encoding UTF-8 \
    -classpath "$platform:$scratch/litert.jar:$scratch/litert-api.jar" \
    -d "$scratch/classes" src/app/foodlife/*.java
"$tools_dir/d8" --min-api 26 --lib "$platform" --output "$scratch/dex" \
    "$scratch"/classes/app/foodlife/*.class "$scratch/litert.jar" "$scratch/litert-api.jar"
zip -q -9 -j "$scratch/unsigned.apk" "$scratch/dex/classes.dex"
zip -q -9 -r "$scratch/unsigned.apk" assets
(cd "$scratch" && zip -q -9 -r unsigned.apk lib)
"$tools_dir/zipalign" -f -p 4 "$scratch/unsigned.apk" "$scratch/aligned.apk"

local_key=build/foodlife-local-debug.p12
if [[ ! -f "$local_key" ]]; then
    keytool -genkeypair -keystore "$local_key" -storetype PKCS12 -storepass android \
        -alias foodlife-local-debug -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=FoodLife local build'
fi
"$tools_dir/apksigner" sign --ks "$local_key" --ks-pass pass:android \
    --out "$scratch/FoodLife-local.apk" "$scratch/aligned.apk"
"$tools_dir/apksigner" verify "$scratch/FoodLife-local.apk"
"$tools_dir/zipalign" -c -p 4 "$scratch/FoodLife-local.apk"
mv -- "$scratch/FoodLife-local.apk" build/FoodLife-local.apk
echo '建置完成，可在 build/FoodLife-local.apk 找到安裝檔。'
