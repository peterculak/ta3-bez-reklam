#!/bin/zsh
# run.sh [--compare DIR] [scenario ...]   no names = all of scenarios.txt
# Results in $FLICKER_OUT (default ~/.cache/ta3-flicker/<time>): rec/*.mp4, shots/*.png (numbered frames), report.txt
set -u
D=${0:a:h}; old=''
if [[ ${1:-} == --compare ]]; then old=$2; shift 2; fi
export FLICKER_OUT=${FLICKER_OUT:-$HOME/.cache/ta3-flicker/$(date +%Y%m%d-%H%M%S)}
V=$HOME/.cache/ta3-flicker/venv
[[ -x $V/bin/python ]] || { python3 -m venv $V && $V/bin/pip -q install numpy pillow; } || exit 1
mkdir -p $FLICKER_OUT/{rec,shots}; rm -f $FLICKER_OUT/names
# the phone can be there twice (USB and Wi-Fi): take the first real one, not an emulator
[[ -n ${ANDROID_SERIAL:-} ]] || export ANDROID_SERIAL=$(adb devices | awk '$2=="device" && $1 !~ /^emulator/ {print $1; exit}')
[[ -n $ANDROID_SERIAL ]] || { echo "No phone connected"; exit 1; }
adb shell dumpsys window | grep -q 'mDreamingLockscreen=true' && { echo "The phone is locked: ask the user to unlock it"; exit 1; }
vol=$(adb shell cmd media_session volume --stream 3 --get | sed -n 's/.*volume is \([0-9]*\).*/\1/p')
restore() {
  adb shell cmd media_session dispatch pause >/dev/null 2>&1
  [[ -n $vol ]] && adb shell cmd media_session volume --stream 3 --set $vol >/dev/null 2>&1
  adb shell rm -f /sdcard/flick.mp4 /data/local/tmp/dev.sh
}
TRAPEXIT() { restore }
adb shell cmd media_session volume --stream 3 --set 0 >/dev/null
adb shell am start -n com.ta3.downloader/.MainActivity >/dev/null 2>&1; sleep 5
grep -v '^[#@]' $D/scenarios.txt | while IFS='|' read -r name steps; do
  name=${name// /}; [[ -n $name ]] || continue
  (( $# )) && [[ ${argv[(Ie)$name]} == 0 ]] && continue
  cat > $FLICKER_OUT/dev.sh <<X
t() { input tap \$1 \$2; }
H() { t 108 2230; }; K() { t 324 2230; }; D() { t 540 2230; }; S() { t 756 2230; }; N() { t 972 2230; }
B() { input keyevent 4; }
A() { am start -n com.ta3.downloader/.MainActivity -a android.intent.action.MAIN -c android.intent.category.LAUNCHER >/dev/null; }
Q() { am force-stop com.ta3.downloader; }
P() { cmd media_session dispatch pause; }
screenrecord --bit-rate 24000000 /sdcard/flick.mp4 & R=\$!
sleep 1.2
$steps
sleep 1.2
kill -INT \$R; wait \$R
X
  adb push -q $FLICKER_OUT/dev.sh /data/local/tmp/dev.sh >/dev/null </dev/null
  adb shell sh /data/local/tmp/dev.sh </dev/null
  adb pull -q /sdcard/flick.mp4 $FLICKER_OUT/rec/$name.mp4 >/dev/null </dev/null
  echo $name >> $FLICKER_OUT/names
done
unfunction TRAPEXIT; restore   # the phone is free again
xargs -P 6 -I{} sh -c "$V/bin/python $D/analyse.py {} > $FLICKER_OUT/{}.txt 2>&1" < $FLICKER_OUT/names
for name in $(cat $FLICKER_OUT/names); do echo "== $name"; cat $FLICKER_OUT/$name.txt; done | tee $FLICKER_OUT/report.txt
echo; echo "SUMMARY  ($FLICKER_OUT)"; grep ' blank, ' $FLICKER_OUT/report.txt
[[ -n $old ]] && { echo "BEFORE   ($old)"; grep ' blank, ' $old/report.txt; }
exit 0
