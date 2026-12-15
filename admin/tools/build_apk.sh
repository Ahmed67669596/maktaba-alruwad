#!/usr/bin/env bash
# Manual (non-Gradle) build of com.maktaba.admin (separate admin app)
# SDK/Kotlin toolchain referenced read-only from ../maktaba-app/tools; deps symlinked. — everything lives under
# ~/workspace/maktaba-app/tools/ (persistent). Never depends on /tmp or /opt.
#
# Why manual: the Gradle daemon cannot run in this VM (Java loopback TCP is
# intercepted by the sandbox egress proxy, and sdkmanager's own HTTP stack
# fails the same way). The SDK/Kotlin/deps here were provisioned with curl.
#
# Key fixes embodied here (see tools/BUILD-NOTES.md for the full audit trail):
#  * Library R classes: aapt2 compiles EVERY AAR's res/ and aapt2 link runs
#    with -R + --extra-packages per library, so the 25 AndroidX R classes
#    (the launch-crash root cause) are generated and dexed.
#  * Toolchain aligned to the Gradle files: Kotlin 1.9.24 + Compose compiler
#    1.5.14 (NOT Kotlin 2.0.x — d8 34 logs malformed-metadata on 2.0 output).
#  * Lifecycle unified on 2.6.2: d8 8.2.2-dev NPEs on LiveData$1 in
#    livedata-core 2.8.2 (verified). Do NOT mix lifecycle versions.
#  * Dex entries are written ZIP_STORED (not DEFLATED).
#  * Debug keystore is generated ONCE at $ROOT/debug.keystore and reused, so
#    the signature is stable across builds (uninstall the old APK first —
#    its signature was from a regenerated keystore).
#  * --main-dex-list is intentionally NOT used: minSdk is 21, so multidex is
#    native and every dex file is loaded at install; no main-dex constraint.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLS="$ROOT/tools"
STUDENT_TOOLS="$(cd "$ROOT/../maktaba-app/tools" && pwd)"
SDK="$STUDENT_TOOLS/android-sdk"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
WORK="$TOOLS/work"
[ -x /usr/lib/jvm/java-17-openjdk-amd64/bin/javac ] && export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 || export JAVA_HOME="$STUDENT_TOOLS/jdk/jdk-17.0.21.1+2"
export PATH="$JAVA_HOME/bin:$PATH"

AAPT2="$BT/aapt2"
D8="$BT/d8"
ZIPALIGN="$BT/zipalign"
APKSIGNER="$BT/apksigner"

log() { echo "[build] $*"; }

[ -x "$AAPT2" ] || { echo "aapt2 missing at $AAPT2"; exit 1; }
[ -f "$ANDROID_JAR" ] || { echo "android.jar missing at $ANDROID_JAR"; exit 1; }

# ---- persistent debug keystore (generated once, reused every build) ----
KEYSTORE="$ROOT/debug.keystore"
if [ ! -f "$KEYSTORE" ]; then
    log "generating persistent debug keystore at $KEYSTORE"
    keytool -genkeypair -alias androiddebugkey -keyalg RSA -keysize 2048 \
        -validity 10000 -storepass android -keypass android \
        -dname "CN=Android Debug, O=Android, C=US" \
        -keystore "$KEYSTORE" \
        || { echo "keytool failed"; exit 1; }
fi

rm -rf "$WORK"
mkdir -p "$WORK/compiled-res" "$WORK/dex" "$WORK/gen-r" "$WORK/r-classes" "$WORK/app-classes"

# ---- 1. dex inputs (deduped) + AAR resources ----
log "preparing dex inputs and AAR resources"
python3 "$TOOLS/prepare_inputs.py" "$ROOT" | tee "$WORK/prepare.log"

# ---- 2. aapt2 compile: app res + every AAR res ----
log "aapt2 compile (app res)"
"$AAPT2" compile --dir "$ROOT/app/src/main/res" -o "$WORK/compiled-res/app.zip"
COMPILED_RES=("$WORK/compiled-res/app.zip")
EXTRA_PKGS=()
while IFS=$'\t' read -r name pkg has_res; do
    [ "$has_res" = "1" ] || continue
    [ -d "$WORK/aar-res/$name/res" ] || continue
    "$AAPT2" compile --dir "$WORK/aar-res/$name/res" -o "$WORK/compiled-res/$name.zip" \
        || { echo "aapt2 compile failed for AAR $name"; exit 1; }
    COMPILED_RES+=("$WORK/compiled-res/$name.zip")
    [ -n "$pkg" ] && EXTRA_PKGS+=(--extra-packages "$pkg")
done < "$WORK/lib-packages.txt"
log "compiled ${#COMPILED_RES[@]} resource sets"

# ---- 3. aapt2 link: generates R.java for the app + every library package ----
log "aapt2 link (generates library R classes)"
LINK_ARGS=()
for z in "${COMPILED_RES[@]}"; do LINK_ARGS+=(-R "$z"); done
"$AAPT2" link -o "$WORK/base.apk" \
    --manifest "$ROOT/app/src/main/AndroidManifest.xml" \
    -I "$ANDROID_JAR" \
    --java "$WORK/gen-r" \
    --auto-add-overlay \
    --min-sdk-version 21 --target-sdk-version 34 \
    "${LINK_ARGS[@]}" "${EXTRA_PKGS[@]}" \
    || { echo "aapt2 link failed"; exit 1; }

# ---- 4. verify all 25 missing R classes were generated ----
log "checking generated R classes"
python3 - "$WORK/gen-r" <<'PYEOF'
import os, sys
gen = sys.argv[1]
# package -> required inner classes (from the dex audit's 25 missing R classes)
need = {
    "androidx/activity": ["id"],
    "androidx/compose/foundation": ["string"],
    "androidx/compose/material3": ["string", "style"],
    "androidx/compose/ui": ["id", "string", "style"],
    "androidx/compose/ui/graphics": ["id"],
    "androidx/core": ["attr", "color", "dimen", "drawable", "id", "integer", "layout", "string", "styleable"],
    "androidx/customview/poolingcontainer": ["id"],
    "androidx/lifecycle/runtime": ["id"],
    "androidx/lifecycle/viewmodel": ["id"],
    "androidx/navigation": ["id", "styleable"],
    "androidx/navigation/common": ["styleable"],
    "androidx/savedstate": ["id"],
    "androidx/startup": ["string"],
}
missing = []
for pkg, inners in need.items():
    p = os.path.join(gen, pkg, "R.java")
    if not os.path.exists(p):
        missing.append(f"{pkg}/R.java (absent)")
        continue
    src = open(p).read()
    for inner in inners:
        if f"class R${inner}" not in src and f"public static final class {inner}" not in src:
            missing.append(f"{pkg}/R${inner}")
if missing:
    print("MISSING R CLASSES:")
    for m in missing:
        print("  ", m)
    sys.exit(1)
print(f"OK: all {sum(len(v) for v in need.values())} R classes generated in {len(need)} packages")
PYEOF

# ---- 5. compile R.java ----
log "compiling R.java"
find "$WORK/gen-r" -name 'R.java' > "$WORK/r-java-list.txt"
javac -source 8 -target 8 -nowarn -d "$WORK/r-classes" @"$WORK/r-java-list.txt"
(cd "$WORK/r-classes" && jar cf "$WORK/dexjars/r-classes.jar" .)
log "R classes compiled: $(find "$WORK/r-classes" -name '*.class' | wc -l) classes"

# ---- 6. compile app Kotlin (1.9.24 + Compose compiler 1.5.14) ----
log "compiling app Kotlin"
KOTLIN_CP="$(cat "$STUDENT_TOOLS/kotlin-compiler-cp.txt")"
APP_CP="$ANDROID_JAR:$WORK/r-classes:$(ls "$WORK"/dexjars/*.jar | paste -sd: -)"
find "$ROOT/app/src/main/java" -name '*.kt' > "$WORK/kotlin-sources.txt"
java -Xmx1536m -cp "$KOTLIN_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -kotlin-home "$STUDENT_TOOLS/kotlin-home" -jvm-target 17 \
    -opt-in=androidx.compose.foundation.ExperimentalFoundationApi \
    -Xplugin="$STUDENT_TOOLS/deps/compose-compiler-1.5.14.jar" \
    -cp "$APP_CP" -d "$WORK/app-classes" @"$WORK/kotlin-sources.txt" \
    > "$WORK/kotlinc.log" 2>&1 || { echo "kotlinc failed:"; tail -40 "$WORK/kotlinc.log"; exit 1; }
log "kotlinc OK: $(find "$WORK/app-classes" -name '*.class' | wc -l) app classes"
(cd "$WORK/app-classes" && jar cf "$WORK/app-classes.jar" .)

# ---- 7. d8 (bash array for inputs; fail on malformed-metadata / NPE) ----
log "d8 dexing"
D8_INPUTS=("$WORK"/dexjars/*.jar "$WORK/app-classes.jar")
"$D8" --min-api 21 --lib "$ANDROID_JAR" --output "$WORK/dex" "${D8_INPUTS[@]}" \
    > "$WORK/d8.log" 2>&1 || { echo "d8 failed:"; tail -40 "$WORK/d8.log"; exit 1; }
if grep -i "malformed kotlin.Metadata\|error occurred when parsing kotlin metadata" "$WORK/d8.log"; then
    echo "d8 reported malformed Kotlin metadata — refusing to ship this dex"
    exit 1
fi
DEX_COUNT=$(ls "$WORK"/dex/classes*.dex 2>/dev/null | wc -l)
[ "$DEX_COUNT" -ge 1 ] || { echo "d8 produced no dex files"; exit 1; }
log "d8 OK: $DEX_COUNT dex files, $(du -h "$WORK/dex" | tail -1)"

# ---- 8. assemble APK (dex STORED) + align + sign ----
log "assembling APK"
python3 "$TOOLS/assemble_apk.py" "$WORK/base.apk" "$WORK/dex" \
    "$ROOT/app/src/main/assets/catalog.json" "$WORK/unsigned.apk"
"$ZIPALIGN" -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
"$APKSIGNER" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
    --out "$ROOT/app-debug.apk" "$WORK/aligned.apk" \
    || { echo "apksigner failed"; exit 1; }

# ---- 9. post-build sanity checks ----
log "verifying APK"
"$AAPT2" dump badging "$ROOT/app-debug.apk" > "$WORK/badging.txt"
head -8 "$WORK/badging.txt"
"$APKSIGNER" verify --verbose "$ROOT/app-debug.apk" | tail -3
python3 - "$ROOT/app-debug.apk" <<'PYEOF'
import zipfile, sys
z = zipfile.ZipFile(sys.argv[1])
dex = sorted(n for n in z.namelist() if n.startswith("classes") and n.endswith(".dex"))
assert dex, "no dex in APK"
for n in dex:
    info = z.getinfo(n)
    assert info.compress_type == zipfile.ZIP_STORED, f"{n} is not STORED"
print(f"OK: dex files in APK (all STORED): {dex}")
PYEOF
log "APK built: $ROOT/app-debug.apk ($(stat -c%s "$ROOT/app-debug.apk") bytes)"
