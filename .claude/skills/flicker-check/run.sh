#!/bin/zsh
# run.sh [--compare DIR] test ...         the named ones; a pattern in quotes = a group ('grow*'); all = every one; no names = only lists them
# run.sh [--compare DIR] --do 'steps'     just these steps, written as in scenarios.txt (called "focus" in the report)
# Each one begins with the app freshly started, on Domov, and ends as PASS, FAIL or NO RESULT (it can't tell: not a pass).
# Exit code: 0 = all passed, 1 = something failed, 3 = something gave no result.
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
known=($(grep -v '^[#@]' $D/scenarios.txt | sed -n 's/^ *\([a-z0-9-]*\) *|.*/\1/p'))
if [[ -z $focus ]] && (( ! $# )); then echo "Name what to run (or all, or --do 'steps'): $known"; exit 1; fi
run=()
for n in $@; do
  [[ $n == all ]] && n='*'
  m=(${(M)known:#${~n}}); (( $#m )) || { echo "No test $n. There are: $known"; exit 1; }
  run+=($m)
done
export PYTHONDONTWRITEBYTECODE=1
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
{ [[ -n $focus ]] && print -r -- "focus | $focus"; (( $#run )) && grep -v '^[#@]' $D/scenarios.txt; } | while IFS='|' read -r name steps; do
  name=${name// /}; [[ -n $name ]] || continue
  [[ $name == focus || ${run[(Ie)$name]} != 0 ]] || continue
  rm -f $FLICKER_OUT/$name.*(N) $FLICKER_OUT/rec/$name.mp4
  print -r -- "$steps" > $FLICKER_OUT/$name.steps
  cat > $FLICKER_OUT/dev.sh <<X
t() { input tap \$1 \$2; }
H() { t 108 2262; }; K() { t 324 2262; }; L() { t 540 2262; }; D() { t 756 2262; }; S() { H; sleep 0.6; H; sleep 0.6; t 999 197; }; N() { t 972 2262; }
B() { input keyevent 4; }
A() { am start -n com.ta3.downloader/.MainActivity -a android.intent.action.MAIN -c android.intent.category.LAUNCHER >/dev/null; }
Q() { am force-stop com.ta3.downloader; }
P() { cmd media_session dispatch pause; }
crashed() { [ "\$(crashes)" = "\$before" ] || echo "FAILED: the app crashed, see crash.txt on the phone"; }
stop() { echo "\$1"; crashed; kill -INT \$R; wait \$R; exit 3; }
look() { # reads the screen
  for i in 1 2 3; do rm -f /sdcard/flick.xml; uiautomator dump /sdcard/flick.xml >/dev/null 2>&1; [ -f /sdcard/flick.xml ] && return; done
  stop "NOT CHECKED: the screen could not be read for '\$1'"
}
E() { look "\$1"; grep -qF "\$1" /sdcard/flick.xml || stop "OFF COURSE: no '\$1' on the screen"; }
T() { # taps the thing with exactly this text or description
  look "\$1"
  set -- "\$1" \$(tr '>' '\n' < /sdcard/flick.xml | grep -F "=\"\$1\"" | head -1 | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
  [ \$# = 5 ] || stop "OFF COURSE: no '\$1' to tap"
  t \$(((\$2+\$4)/2)) \$(((\$3+\$5)/2))
}
HAS() { for n in 1 2 3; do look "\$1"; grep -qF "\$1" /sdcard/flick.xml && return; sleep 1; done; stop "FAILED: no '\$1' on the screen"; }
NOT() { look "\$1"; grep -qF "\$1" /sdcard/flick.xml && stop "FAILED: '\$1' is on the screen"; }
sound() { dumpsys media_session | grep -A14 'package=com.ta3.downloader' | sed -n 's/.*state=PlaybackState {state=\([A-Z_]*\).*/\1/p' | head -1; }
PLAYS() { for n in 1 2 3 4 5 6 7 8; do [ "\$(sound)" = PLAYING ] && return; sleep 1; done; stop "FAILED: the player doesn't play"; }
QUIET() { [ "\$(sound)" != PLAYING ] || stop "FAILED: the player plays"; }
crashes() { grep -c CRASH /sdcard/Android/data/com.ta3.downloader/files/crash.txt 2>/dev/null; }
before=\$(crashes)
Q; sleep 0.5; A; sleep 4
screenrecord --bit-rate 24000000 /sdcard/flick.mp4 & R=\$!
sleep 1.2
$steps
sleep 1.2
crashed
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
echo; echo "SUMMARY  ($FLICKER_OUT)"
for name in $(cat $FLICKER_OUT/names); do
  o=$FLICKER_OUT/$name
  if grep -q '^FAILED' $o.course; then r=FAIL; why=$(grep -h '^FAILED' $o.course | paste -sd ';' -)
  elif grep -qE '^(OFF COURSE|NOT CHECKED)' $o.course; then r='NO RESULT'; why=$(grep -hE '^(OFF COURSE|NOT CHECKED)' $o.course)
  elif ! grep -q ' blank, ' $o.txt; then r='NO RESULT'; why="the recording could not be measured, see $o.txt"
  elif why=$(grep -E '^   (BLANK|JUMP|BACK AND FORTH|EMPTY)' $o.txt | sed 's/^ *//' | paste -sd ';' -); [[ -n $why ]]; then r=FAIL
  elif ! grep -qE '(^|[ ;])(E|T|HAS|NOT|PLAYS|QUIET)([ ;]|$)' $o.steps; then r='NO RESULT'; why='nothing in it checks that it reached its screens (E)'
  else r=PASS; why=$(grep ' blank, ' $o.txt | sed 's/^[^:]*: //'); fi
  echo "$r  $name: $why"
done | tee $FLICKER_OUT/verdict.txt
[[ -n $old ]] && { echo "BEFORE   ($old)"; grep ' blank, ' $old/report.txt; }
grep -q '^FAIL' $FLICKER_OUT/verdict.txt && exit 1
grep -q '^NO RESULT' $FLICKER_OUT/verdict.txt && exit 3
exit 0
