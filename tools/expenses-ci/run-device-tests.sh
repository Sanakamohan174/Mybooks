#!/usr/bin/env bash
# Runs inside the emulator step. Installs the app, sends bank-style texts to the emulator as real incoming SMS,
# then runs the device tests. Exit code is non-zero if any test failed.
set -u
P=com.bookshelf.expenses
R=androidx.test.runner.AndroidJUnitRunner
mkdir -p ci-out
adb logcat -c || true
adb shell settings put global hide_error_dialogs 1 || true
./gradlew :expenses:installDebug :expenses:installDebugAndroidTest --stacktrace || exit 1
for perm in READ_SMS RECEIVE_SMS POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$perm || true; done
adb shell am instrument -w -e class $P.PrepareTest $P.test/$R | tee ci-out/prepare.txt

send() { adb emu sms send 5551234567 "$1"; sleep 3; }
send "Sent Rs.600.00 From HDFC Bank A/C *1234 To SWIGGY On 12/01/24 Ref 401234567890 Not You? Call 18002586161"
send "Money Received - INR 2,500.00 in your A/c XX1234 on 12-01-24 from VPA ramesh.k@okaxis (UPI Ref No 401234567891). Avl bal: INR 12,340.50"
send "INR 300.00 debited A/c no. XX2468 12-01-24, 10:12:33 UPI/P2M/401234567895/UBER INDIA SYSTEMS Not you? SMS BLOCKUPI Cust ID to 919951860002 Axis Bank"
send "123456 is your OTP for txn of Rs.999.00 at AMAZON on HDFC Bank Card x4321. Valid for 5 mins. Do not share."
send "Rs.1,499.00 spent on HDFC Bank Card x4321 at FLIPKART INTERNET PVT LTD on 2024-01-12:10:12:33.Not You? To Block+Reissue Call 18002586161"
# Same Swiggy payment again (some banks send two texts): must not be added twice.
send "Sent Rs.600.00 From HDFC Bank A/C *1234 To SWIGGY On 12/01/24 Ref 401234567890."
sleep 8
adb shell content query --uri content://sms/inbox --projection address:body | head -20 > ci-out/inbox.txt 2>&1 || true

adb shell am instrument -w -r -e class $P.DeviceTest $P.test/$R > ci-out/instrument.txt 2>&1
cat ci-out/instrument.txt | tail -80
# Step 3: SMS refused for good (as for a sideloaded app with restricted settings) -> Allow shows the steps.
adb shell pm revoke $P android.permission.READ_SMS || true
adb shell pm revoke $P android.permission.RECEIVE_SMS || true
adb shell pm set-permission-flags $P android.permission.READ_SMS user-fixed || true
adb shell pm set-permission-flags $P android.permission.RECEIVE_SMS user-fixed || true
adb shell am instrument -w -r -e class $P.SmsHelpTest $P.test/$R > ci-out/instrument-help.txt 2>&1
tail -30 ci-out/instrument-help.txt
adb shell ls /data/local/tmp/spendsplit-ci || true
mkdir -p ci-out/screens && adb pull /data/local/tmp/spendsplit-ci ci-out/screens/ || true
adb logcat -d -v time > ci-out/logcat-full.txt || true
grep -E "SpendSplitTest|ExpenseSms|ExpenseRepo|AndroidRuntime|FATAL" ci-out/logcat-full.txt | tail -300 > ci-out/logcat-filtered.txt || true
if grep -q "^OK (" ci-out/instrument.txt && grep -q "^OK (" ci-out/instrument-help.txt; then echo "device tests passed"; exit 0; fi
echo "device tests FAILED"
exit 1
