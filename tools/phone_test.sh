#!/bin/bash
# Runs on a virtual phone from .github/workflows/phone_test.yml: update from the released version, then check
# storage, memory, the catch list and an identification. Prints FAIL lines and exits 1 if anything is wrong.
P=com.infiniteloopinc.specidex; D=/data/data/$P; BAD=0
say() { echo "=== $*"; }
check() { if eval "$2"; then echo "PASS $1"; else echo "FAIL $1"; BAD=1; fi; }
sh_() { adb shell "$@" | tr -d '\r'; }
launch() { adb logcat -c; adb shell am start -W -n $P/.MainActivity | grep -i time; }
stop() { adb shell am force-stop $P; sleep 2; }
text() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml; }
ready() { # waits until the Catch button works, and says how long that took
  local t0=$SECONDS
  for _ in $(seq 100); do
    text | grep -q "Opening field guide" || { text | grep -q "Catch" && { echo "ready after about $((SECONDS - t0)) s"; return 0; }; }
    sleep 1
  done
  echo "FAIL the app never got ready"; BAD=1; adb logcat -d | grep -iE "specidex|AndroidRuntime|lowmem" | tail -30; return 1
}
tap() { # taps the middle of the first thing whose words match
  local b; b=$(text | grep -oE "text=\"[^\"]*$1[^\"]*\"[^>]*bounds=\"\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]\"" | head -1 | grep -oE "[0-9]+" | tail -4)
  set -- $b; [ -n "$4" ] && adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
}
shot() { adb exec-out screencap -p > s.png; python3 -m pip -q install pillow 2>/dev/null
  python3 -c "from PIL import Image; i=Image.open('s.png').convert('RGB'); i.thumbnail((400,900)); i.save('s.jpg',quality=60)"; echo "SHOT $1 $(base64 -w0 s.jpg)"; }
memory() { sh_ dumpsys meminfo $P | grep -E "TOTAL PSS|Native Heap  |Java Heap|\.apk mmap|Other mmap" ; sh_ "grep -E 'VmHWM|VmRSS|RssAnon|RssFile' /proc/\$(pidof $P)/status"; }
put() { adb push "$1" /data/local/tmp/f >/dev/null; adb shell "cp /data/local/tmp/f $D/$2 && chown \$(stat -c %u:%g $D/files) $D/$2 && restorecon $D/$2"; }

adb root; sleep 5; adb wait-for-device
adb shell settings put global hide_error_dialogs 1 # "Pixel Launcher isn't responding" would cover the app
sleep 30; adb shell input keyevent HOME
say "1. The released version"
adb install -g old.apk; launch; ready; sleep 5; memory
sh_ "ls -la $D/no_backup"; stop

say "2. A collection: a common bee caught when it was 'Legendary' (400), twice; a snow leopard at 10; a dog under each of its two old names; an unknown photo"
python3 - <<PY
import json
def c(i, s, t, p): return dict(id=i, speciesId=s, variant=None, time=t, photo="$D/files/catches/%s.jpg" % i, thumb="$D/files/catches/%s_t.jpg" % i, points=p, confidence=0.9, cover=False)
json.dump([c("a", "Apis mellifera", 1790000000000, 400), c("b", "Apis mellifera", 1790000100000, 0), c("d", "Panthera uncia", 1790000200000, 10), c("e", "Canis familiaris", 1790000250000, 10), c("f", "Canis lupus familiaris", 1790000260000, 10)], open("catches.json", "w"))
json.dump([dict(id="p", time=1790000300000, photo="$D/files/catches/u.jpg", thumb="$D/files/catches/u.jpg")], open("un.json", "w"))
PY
for f in a a_t b b_t d d_t e e_t f f_t u; do put photo.jpg files/catches/$f.jpg; done
put catches.json files/catches.json; put un.json files/unidentified.json

say "3. Update to the new version"
adb install -r -g new.apk; launch; ready; sleep 5; memory
adb logcat -d | grep "Specidex"
sh_ "ls -la $D/no_backup $D/files; du -sh $D"
sh_ "ls $D/no_backup"; check "no copies of the models" '! sh_ "ls $D/no_backup" | grep -q onnx'
adb shell cat $D/files/catches.json > now.json; cat now.json; echo
points() { python3 -c "
import json; c=json.load(open('now.json')); s=json.load(open('app/src/main/assets/species.json'))['species']; P=[10,25,60,150,400]
want={k: P[s[k]['rarity']] for k in ('Apis mellifera','Panthera uncia','Canis lupus familiaris')}
print('species rarities give', want, 'the list says', [(x['speciesId'], x['points']) for x in c])
assert [x['points'] for x in c]==[want['Apis mellifera'],0,want['Panthera uncia'],want['Canis lupus familiaris'],0] and [x['speciesId'] for x in c[3:]]==['Canis lupus familiaris']*2"; }
check "points follow the current rarity" points
check "spare copy is the same" 'adb shell cat $D/files/catches.backup.json | cmp - now.json'
shot home

say "4. Identify from Unidentified: a ladybird, a dog and a farm duck"
identify() { # $1 photo, $2 the scientific name to expect
  stop; put $1 files/catches/u.jpg; put un.json files/unidentified.json; launch; ready; sleep 2
  local T T1; tap Unidentified; sleep 3; adb shell input tap 60 190; sleep 3; T1=$SECONDS; tap Rescan
  for _ in $(seq 60); do sleep 2; T=$(text); echo "$T" | grep -qi "sure\|not sure\|can't\|safety information\|dangerous\|Take care" && break; done
  echo "$T" | grep -oE 'text="[^"]+"' | tr '\n' ' '; echo; echo "waited $((SECONDS - T1)) s"
  echo "$T" | grep -qi "$2"
}
check "ladybird" 'identify photo.jpg "Coccinella septempunctata"'
memory; shot ladybird
check "dog" 'identify dog.jpg "\"Dog\"\|Canis lupus familiaris"'; shot dog
check "farm duck" 'identify duck.jpg "Anas platyrhynchos"'; shot duck

say "4a. Danger: a ladybird, a viper, a grass snake and a fly agaric"
danger() { text | grep -q "$1"; }
check "ladybird again" 'identify photo.jpg "Coccinella septempunctata"'
check "ladybird is not known to be dangerous" 'danger "Not known to be dangerous"'
catchit() { adb shell input swipe 160 500 160 150 300; sleep 1; tap "Catch it"; sleep 6; }
panel() { for n in 1 2 3 4; do danger " Safety\"" && break; adb shell input swipe 160 460 160 250 600; sleep 2; done; adb shell input swipe 160 420 160 250 600; sleep 2; }
catchit; panel; shot firstgreen
check "first green card is open" 'danger "We know of no serious"'
identify photo.jpg "Coccinella septempunctata"; adb shell input swipe 160 500 160 150 300; sleep 1; tap "Add photo"; sleep 6; panel; shot secondgreen
check "second green card is closed" 'danger " Safety\"" && ! danger "We know of no serious"'
tap "Safety"; sleep 2; shot tapped
check "a tap opens it" 'danger "We know of no serious"'
check "viper" 'identify viper.jpg "Vipera"'
check "viper is dangerous" 'danger "text=\"Dangerous\""'; shot viper
adb shell input swipe 160 500 160 150 300; sleep 1; tap "Catch it"; sleep 6; shot vipercard1
for n in 2 3; do adb shell input swipe 160 520 160 160 600; sleep 2; shot vipercard$n; danger "If it happens" && PANEL=1; done
check "viper card has the safety panel" '[ "$PANEL" = 1 ]'
identify grass.jpg "Natrix"; shot grass
check "false widow" 'identify widow.jpg "Steatoda"'
check "false widow is rarely serious" 'danger "rarely serious"'; shot widow
adb shell input swipe 160 500 160 150 300; sleep 1; tap "Catch it"; sleep 6; CALM=0
for n in 1 2 3 4; do adb shell input swipe 160 520 160 220 600; sleep 2; shot widowcard$n; danger "feel like a wasp sting" && CALM=1; danger "even if you feel fine" && CALM=2; done
check "false widow card is calm and clear" '[ "$CALM" = 1 ]'
check "fly agaric" 'identify agaric.jpg "Amanita"'
check "fly agaric is dangerous" 'danger "text=\"Dangerous\""'; shot agaric
stop; put now.json files/catches.json; put now.json files/catches.backup.json

say "4b. Mark the animal: a photo with a small ladybird in the corner of a busy picture"
python3 - <<'PY'
from PIL import Image
big, bug = Image.open("dog.jpg").convert("RGB").resize((1200, 900)), Image.open("photo.jpg").convert("RGB")
w, h = bug.size
side = min(w, h)
big.paste(bug.crop(((w - side) // 2, (h - side) // 2, (w + side) // 2, (h + side) // 2)).resize((300, 300)), (860, 40))
big.save("corner.jpg", quality=92)
PY
check "without a box it's the dog" 'identify corner.jpg "Canis lupus familiaris"'
stop; put corner.jpg files/catches/u.jpg; put un.json files/unidentified.json; launch; ready; sleep 2
tap Unidentified; sleep 3; adb shell input tap 60 190; sleep 3; shot pending; tap "Mark it"; sleep 3; shot mark
B=$(text | grep -oE 'content-desc="Photo to mark"[^>]*bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | grep -oE "[0-9]+" | tail -4); echo "photo area: $B"
swipe=$(python3 - $B <<'PY'
import sys
l, t, r, b = map(int, sys.argv[1:])
s = min((r - l) / 1200, (b - t) / 900)
x, y = l + (r - l - 1200 * s) / 2, t + (b - t - 900 * s) / 2
print(int(x + 862 * s), int(y + 45 * s), int(x + 1158 * s), int(y + 335 * s), 700)
PY
)
adb shell input swipe $swipe; sleep 1; shot box; tap "Identify this"
for _ in $(seq 40); do sleep 2; T=$(text); echo "$T" | grep -qi "% sure\|can't" && break; done
echo "$T" | grep -oE 'text="[^"]+"' | tr '\n' ' '; echo; shot boxed
check "with a box it's the ladybird" 'echo "$T" | grep -qi "Coccinella septempunctata"'
stop

say "4c. The camera, then a second photo"
shutter() { sleep 6; adb shell input keyevent 27; sleep 6; shot "camera$1"
  B=$(text | grep -oE 'resource-id="[^"]*(done_button|btn_done|confirm)[^"]*"[^>]*bounds="[^"]+"' | grep -oE "\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]" | head -1 | grep -oE "[0-9]+"); set -- $B
  [ -n "$4" ] && adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)) || { echo "no confirm button found:"; text | grep -oE 'resource-id="[^"]+"' | sort -u | tail -12; }; }
scanned() { for _ in $(seq 40); do sleep 2; T=$(text); echo "$T" | grep -qi "% sure\|Not sure what" && break; done; sleep 6; T=$(text); echo "$T" | grep -oE 'text="[^"]+"' | tr '\n' ' '; echo; }
launch; ready; sleep 1; adb shell input tap 160 562; sleep 3; tap "camera"; shutter one; scanned; shot first
adb shell input swipe 160 500 160 200 300; sleep 1; tap "Add a second photo"; shutter two; scanned; adb shell input swipe 160 500 160 200 300; sleep 1; shot second
check "a second photo was used" 'text | grep -q "Replace the second photo"'
stop

say "5. A damaged list"
printf '[{"id":"a","speciesId":"Apis mel' > broken.json; put broken.json files/catches.json
launch; ready; sleep 2; stop
adb shell cat $D/files/catches.json > after.json
check "restored from the spare copy" "cmp after.json now.json"
check "damaged file kept aside" 'sh_ "ls $D/files" | grep -q catches.damaged.json'

say "6. Android's backup, then a fresh install"
launch; ready; adb shell input keyevent HOME; sleep 3 # Android skips apps that were force-stopped
adb shell bmgr enable true; T0=$(sh_ bmgr list transports | grep -o "com.android.localtransport[^ ]*" | head -1); adb shell bmgr transport "$T0"
adb shell settings put secure backup_local_transport_parameters 'is_encrypted=true'
sh_ bmgr backupnow $P
adb uninstall $P; adb install -g new.apk; sh_ bmgr restore 1 $P; sleep 3
sh_ "ls -la $D/files"
adb shell cat $D/files/catches.json > restored.json
check "catch list came back" "cmp restored.json now.json"
launch; ready; sleep 3; shot restored
say "7. Achievements: 120 species, every rarity and every group"
stop; python3 - <<PY
import json
S = json.load(open("app/src/main/assets/species.json"))["species"]
G = ["mammal", "bird", "reptile", "amphibian", "fish", "insect", "arachnid", "crustacean", "mollusc", "plant", "fungus"]
ok = [(i, e) for i, e in S.items() if e["rank"] == "SPECIES" and len(i.split()) == 2]
pick = [next(i for i, e in ok if e["group"] == g) for g in G] + [next(i for i, e in ok if e["rarity"] == r) for r in range(5)]
snakes = ["Python regius", "Pantherophis guttatus", "Boa constrictor", "Lampropeltis californiae", "Heterodon nasicus", "Naja naja", "Morelia viridis", "Micrurus carvalhoi"]
sea = set(open("app/src/main/assets/sea.txt").read().split("\n"))
new = [i for i, e in ok if e["group"] == "amphibian"][:8] + [i for i, e in ok if e["order"] == "Araneae"][:10]
extra = [i for i, _ in ok if i in sea and S[i]["group"] in ("fish", "mollusc", "other")][:14]
not_snakes = [i for i, _ in ok if S[i]["group"] not in ("reptile", "amphibian", "arachnid") and i not in sea]
pick = [next(i for i in not_snakes if S[i]["group"] == g) for g in G if g not in ("reptile", "amphibian", "arachnid")] + [next(i for i in not_snakes if S[i]["rarity"] == r) for r in range(5)]
pick = list(dict.fromkeys([p for p in pick if S[p]["group"] not in ("reptile", "amphibian", "arachnid") and p not in sea] + snakes + new + extra + [i for i, e in ok if e["group"] == "bird"][:50] + not_snakes[:200]))[:150]
P = [10, 25, 60, 150, 400]
json.dump([dict(id="a", speciesId=s, variant=None, time=1790000000000 + k * 1000, photo="$D/files/catches/a.jpg", thumb="$D/files/catches/a_t.jpg", points=P[S[s]["rarity"]], confidence=0.9, cover=False) | dict(id="x%d" % k) for k, s in enumerate(pick)], open("many.json", "w"))
json.dump(dict(body="f", skin="#C98B62", hairColor="#2B1D14", hair="bob", beard="none", face="smile", outfit="labcoat", hat="laurel", gear="satchel", companion="chameleon"), open("avatar.json", "w"))
PY
for f in a a_t; do put photo.jpg files/catches/$f.jpg; done; put many.json files/catches.json; put many.json files/catches.backup.json
adb shell cat $D/shared_prefs/specidex.xml > prefs.xml
python3 -c "
import re, html; s = open('prefs.xml').read(); s = re.sub(r'<string name=.avatar.>.*?</string>', '', s, flags=re.S)
open('prefs.xml','w').write(s.replace('</map>', '<string name=\"avatar\">' + html.escape(open('avatar.json').read()) + '</string></map>'))"
put prefs.xml shared_prefs/specidex.xml
menu() { local b; b=$(text | grep -oE 'content-desc="Menu"[^>]*bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | grep -oE "[0-9]+" | tail -4); set -- $b; adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 2; }
launch; ready; sleep 3; menu; tap "Achievements"; sleep 3; shot achieve1; A=$(text); adb shell input swipe 160 520 160 260 600; sleep 2; shot achieve2; A="$A$(text)"
check "Centurion earned" 'echo "$A" | grep -q "Unlocked: Lab coat and Laurel wreath"'
check "Full spectrum earned" 'echo "$A" | grep -q "Unlocked: Rainbow chameleon"'
check "A bit of everything earned" 'echo "$A" | grep -q "Unlocked: Explorer"'
adb shell input keyevent BACK; sleep 2; menu; tap "Your explorer"; sleep 3; shot explorer1; tap "Outfits"; sleep 2; shot explorer2; tap "Hats"; sleep 2; shot explorer3; tap "Pals"; sleep 2; shot explorer4
adb shell input keyevent BACK; sleep 2; menu; tap "Achievements"; sleep 3; A=""; for n in 1 2 3 4 5 6 7 8 9 10; do A="$A$(text)"; adb shell input swipe 160 520 160 260 600; sleep 2; done
check "tree frog earned with 8" 'echo "$A" | grep -q "Unlocked: Tree frog card back"'
check "orb weaver earned with 10" 'echo "$A" | grep -q "Unlocked: Orb weaver card back"'
check "octopus not earned with 14" 'echo "$A" | grep -q "14 of 15"'
check "great flock earned" 'echo "$A" | grep -q "Unlocked: The great flock card back"'
check "snake pit earned" 'echo "$A" | grep -q "Unlocked: Snake pit card back"'
adb shell input keyevent BACK; sleep 2; menu; tap "Card backs"; sleep 5; shot backs1; adb shell input swipe 160 520 160 220 600; sleep 3; shot backs2; adb shell input swipe 160 520 160 220 600; sleep 3; shot backs3
say "8. The dragon's egg"
eggcatches() { # the catches to put in: species ids
  stop; python3 - "$D" "$@" <<'PY'
import json, sys
d, ids = sys.argv[1], sys.argv[2:]
json.dump([dict(id="e%d" % k, speciesId=s, variant=None, time=1790000000000 + k * 1000, photo=d + "/files/catches/a.jpg", thumb=d + "/files/catches/a_t.jpg", points=10, confidence=0.9, cover=False) for k, s in enumerate(ids)], open("egg.json", "w"))
PY
  put egg.json files/catches.json; put egg.json files/catches.backup.json; launch; ready; sleep 3; }
pals() { menu; tap "Your explorer"; sleep 3; tap "Pals"; sleep 2; }
eggcatches "Dracaena draco" "Antirrhinum majus"; pals; shot egg0
check "no egg without a secret dragon" '! danger "mysterious egg"'
eggcatches "secret:eastern_dragon" "Dracaena draco" "Antirrhinum majus"; pals; shot egg1
check "an egg with two cracks" 'danger "The shell has cracked"'
check "no dragon yet" '! danger "Tiny dragon"'
tap "The shell has cracked"; sleep 2; shot riddle; adb shell input swipe 160 480 160 200 500; sleep 1
check "the riddle opens" 'danger "Find them all, and I will wake"'
adb shell input keyevent BACK; sleep 1
check "bearded dragon" 'identify pogona.jpg "Pogona\\|Unidentified reptile\\|Bearded Dragon"'
adb shell input swipe 160 500 160 150 300; sleep 1; tap "Catch it"
for n in 1 2 3 4 5 6 7 8 9 10 11 12; do sleep 0.6; shot hatch$n; done; sleep 4; shot hatched
check "the egg hatches" 'danger "Take it with you"'
tap "Take it with you"; sleep 2; stop; launch; ready; sleep 3; shot dragonhome; pals; shot dragonpal
adb shell input swipe 160 535 160 465 500; sleep 1
check "the dragon is a pal and the egg is gone" 'danger "Tiny dragon" && ! danger "mysterious egg"'
check "no crashes" '! adb logcat -d | grep -q "FATAL EXCEPTION"'
exit $BAD
