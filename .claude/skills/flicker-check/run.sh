#!/bin/zsh
# run.sh [--compare DIR] scenario ...     the named ones; all = every one; no names = only lists them
# run.sh [--compare DIR] --do 'steps'     just these steps, written as in scenarios.txt (called "focus" in the report)
# Each one begins with the app freshly started, on Domov.
# Results in $FLICKER_OUT (default ~/.cache/ta3-flicker/<time>): rec/*.mp4, shots/*.png (numbered frames), report.txt
set -u
D=${0:a:h}; old=''; focus=''
while [[ ${1:-} == --* ]]; do
  case $1 in
    --compare) old=${2:?folder of an earlier run}; shift 2;;
    --do) focus=${2:?steps}; shift 2;;
    *) echo "Unknown option $1"; exit 1;;
  esac
done
known=($(grep -v '^[#@]' $D/scenarios.txt | sed -n 's/^ *\([a-z]*\) *|.*/\1/p'))
if [[ -z $focus ]] && (( ! $# )); then echo "Name what to run (or all, or --do 'steps'): $known"; exit 1; fi
for n in $@; do [[ $n == all || ${known[(Ie)$n]} != 0 ]] || { echo "No scenario $n. There are: $known"; exit 1; }; done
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
  adb shell rm -f /sdcard/flick.mp4 /sdcard/flick.xml /data/local/tmp/dev.sh
}
TRAPEXIT() { restore }
adb shell cmd media_session volume --stream 3 --set 0 >/dev/null
{ [[ -n $focus ]] && print -r -- "focus | $focus"; (( $# )) && grep -v '^[#@]' $D/scenarios.txt; } | while IFS='|' read -r name steps; do
  name=${name// /}; [[ -n $name ]] || continue
  [[ $name == focus || ${argv[(Ie)all]} != 0 || ${argv[(Ie)$name]} != 0 ]] || continue
  cat > $FLICKER_OUT/dev.sh <<X
t() { input tap \$1 \$2; }
H() { t 108 2230; }; K() { t 324 2230; }; D() { t 540 2230; }; S() { t 756 2230; }; N() { t 972 2230; }
B() { input keyevent 4; }
A() { am start -n com.ta3.downloader/.MainActivity -a android.intent.action.MAIN -c android.intent.category.LAUNCHER >/dev/null; }
Q() { am force-stop com.ta3.downloader; }
P() { cmd media_session dispatch pause; }
E() { # the screen must show this text, else the taps have gone astray: stop here
  for i in 1 2 3; do rm -f /sdcard/flick.xml; uiautomator dump /sdcard/flick.xml >/dev/null 2>&1; [ -f /sdcard/flick.xml ] && break; done
  [ -f /sdcard/flick.xml ] || { echo "NOT CHECKED: the screen could not be read for '\$1'"; return; }
  grep -qF "\$1" /sdcard/flick.xml || { echo "OFF COURSE: no '\$1' on the screen"; kill -INT \$R; wait \$R; exit 3; }
}
Q; sleep 0.5; A; sleep 4
screenrecord --bit-rate 24000000 /sdcard/flick.mp4 & R=\$!
sleep 1.2
$steps
sleep 1.2
kill -INT \$R; wait \$R
X
  adb push -q $FLICKER_OUT/dev.sh /data/local/tmp/dev.sh >/dev/null </dev/null
  adb shell sh /data/local/tmp/dev.sh </dev/null > $FLICKER_OUT/$name.course
  adb pull -q /sdcard/flick.mp4 $FLICKER_OUT/rec/$name.mp4 >/dev/null </dev/null
  echo $name >> $FLICKER_OUT/names
done
unfunction TRAPEXIT; restore   # the phone is free again
xargs -P 6 -I{} sh -c "$V/bin/python $D/analyse.py {} > $FLICKER_OUT/{}.txt 2>&1" < $FLICKER_OUT/names
for name in $(cat $FLICKER_OUT/names); do echo "== $name"; cat $FLICKER_OUT/$name.course $FLICKER_OUT/$name.txt; done | tee $FLICKER_OUT/report.txt
echo; echo "SUMMARY  ($FLICKER_OUT)"; grep -E ' blank, |^OFF COURSE|^NOT CHECKED' $FLICKER_OUT/report.txt
[[ -n $old ]] && { echo "BEFORE   ($old)"; grep ' blank, ' $old/report.txt; }
grep -q '^OFF COURSE' $FLICKER_OUT/report.txt && { echo 'A scenario did not reach its screens: its numbers mean nothing'; exit 3; }
exit 0
