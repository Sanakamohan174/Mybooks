# SpendSplit (expense tracker + bill splitting)

A separate Android app in this repo (module `expenses/`, package `com.bookshelf.expenses`).

- Reads bank, credit card, UPI and wallet SMS on the phone (READ_SMS / RECEIVE_SMS, asked at first use) and adds
  them as expenses: amount, merchant, account, reference number, category guess. Duplicate texts for one payment are skipped.
- No internet permission: messages and data never leave the phone. Data lives in the app's private storage
  (`expenses.json`), with CSV export and JSON backup/restore.
- Splitting: friends, groups, one-to-one splits; equally, exact amounts, shares or percent; balances,
  fewest-payments "simplify debts", settle up. A bank payment can be linked to a split so only your share counts,
  and a UPI payment to or from a friend can be marked as a settle-up.

Build: `.github/workflows/expense-tracker.yml` runs unit tests, an emulator test that sends real SMS to the
emulator and drives the screens, then publishes `ExpenseTracker.apk` to the `expense-tracker` release.
