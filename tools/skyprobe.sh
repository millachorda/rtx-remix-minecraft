#!/bin/bash
# Waits for the user's dev client to close, then runs still-shot passes with
# far LOD / extended horizon toggled to find what draws the floating sky object.
R=/c/Users/ikerm/Desktop/mod/rtx-remix-minecraft
alive() { powershell -NoProfile -Command "@(Get-CimInstance Win32_Process -Filter \"Name like 'java%'\" | Where-Object { \$_.CommandLine -match 'DevLaunch' }).Count"; }
while [ "$(alive | tr -d '\r')" != "0" ]; do sleep 20; done
echo "user closed game $(date)"
export JAVA_HOME="C:/Program Files/Eclipse Adoptium/jdk-21.0.13.10002-hotspot"
for v in default nohorizon nolod; do
  case $v in default) opts="";; nohorizon) opts="-Drtxremix.extendedHorizon=false";; nolod) opts="-Drtxremix.farTerrainLod=false -Drtxremix.extendedHorizon=false";; esac
  rm -f $R/run/benchmark/screenshots/*.png
  cd $R; JAVA_TOOL_OPTIONS="$opts" ./gradlew.bat ":versions:26.3:neoforge:runClient" "-PmcVersion=26.3" "-Ploader=neoforge" -PquickPlay=rtxtest -x syncRuntimeRemixMods --max-workers=2 --console=plain > /c/Users/ikerm/Desktop/mod/probe-$v.log 2>&1 &
  powershell -NoProfile -ExecutionPolicy Bypass -File /c/Users/ikerm/Desktop/mod/tools/park.ps1 >/dev/null
  until grep -q "Performance Report" $R/run/logs/latest.log 2>/dev/null; do sleep 5; done
  sleep 150
  echo '{"benchmarkWorld":"rtx-benchmark","mode":"stills","shotSet":"sky","cameraStorageKey":"rtxtest","shotSetDirectory":"C:/Users/ikerm/Desktop/mod/shots","exitOnComplete":true}' > $R/run/benchmark/auto_benchmark.json
  while [ "$(alive | tr -d '\r')" != "0" ]; do sleep 10; done
  mkdir -p /c/Users/ikerm/Desktop/mod/shots/$v; cp $R/run/benchmark/screenshots/*.png /c/Users/ikerm/Desktop/mod/shots/$v/ 2>/dev/null
  echo "$v done: $(ls /c/Users/ikerm/Desktop/mod/shots/$v | wc -l) shots"
done
