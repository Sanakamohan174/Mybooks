package com.bookshelf.expenses.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Message shapes as Indian banks, card issuers and UPI apps send them (numbers and names made up). */
class SmsParserTest {

    private data class Case(
        val sender: String,
        val body: String,
        val amount: Long,
        val type: TxnType,
        val merchant: String? = null,
        val account: String? = null,
        val ref: String? = null,
        val mode: PayMode? = null,
    )

    private val cases = listOf(
        Case("VM-HDFCBK", "Sent Rs.500.00\nFrom HDFC Bank A/C *1234\nTo SWIGGY\nOn 12/01/24\nRef 401234567890\nNot You?\nCall 18002586161/SMS BLOCK UPI to 7308080808",
            50000, TxnType.DEBIT, "Swiggy", "1234", "401234567890", PayMode.UPI),
        Case("VM-HDFCBK", "Sent Rs.600.00 From HDFC Bank A/C *1234 To SWIGGY On 12/01/24 Ref 401234567890 Not You? Call 18002586161",
            60000, TxnType.DEBIT, "Swiggy", "1234", "401234567890", PayMode.UPI),
        Case("AD-HDFCBK", "Money Received - INR 2,500.00 in your A/c XX1234 on 12-01-24 from VPA ramesh.k@okaxis (UPI Ref No 401234567891). Avl bal: INR 12,340.50",
            250000, TxnType.CREDIT, "Ramesh K", "1234", "401234567891", PayMode.UPI),
        Case("JD-ICICIB", "ICICI Bank Acct XX123 debited for Rs 250.00 on 12-Jan-24; ZOMATO credited. UPI:401234567892. Call 18002662 for dispute. SMS BLOCK 123 to 9215676766.",
            25000, TxnType.DEBIT, "Zomato", "123", "401234567892", PayMode.UPI),
        Case("VK-ICICIT", "INR 1,234.00 spent using ICICI Bank Card XX9876 on 12-Jan-24 on IND*Amazon. Avl Limit: INR 1,00,000.00. If not you, call 1800 2662/SMS BLOCK 9876 to 9215676766",
            123400, TxnType.DEBIT, "Amazon", "9876", null, PayMode.CARD),
        Case("BZ-HDFCBK", "Rs.1,499.00 spent on HDFC Bank Card x4321 at FLIPKART INTERNET PVT LTD on 2024-01-12:10:12:33.Not You? To Block+Reissue Call 18002586161/SMS BLOCK CC 4321 to 7308080808",
            149900, TxnType.DEBIT, "Flipkart Internet", "4321", null, PayMode.CARD),
        Case("VM-SBIUPI", "Dear UPI user A/C X5678 debited by 20.0 on date 12Jan24 trf to CHAI POINT Refno 401234567893. If not u? call 1800111109. -SBI",
            2000, TxnType.DEBIT, "Chai Point", "5678", "401234567893", PayMode.UPI),
        Case("AD-SBIINB", "Dear SBI User, your A/c X5678-credited by Rs.15000 on 12Jan24 transfer from ACME TECH Ref No 401234567894 -SBI",
            1500000, TxnType.CREDIT, "Acme Tech", "5678", "401234567894", null),
        Case("CP-AXISBK", "INR 300.00 debited\nA/c no. XX2468\n12-01-24, 10:12:33\nUPI/P2M/401234567895/UBER INDIA SYSTEMS\nNot you? SMS BLOCKUPI Cust ID to 919951860002\nAxis Bank",
            30000, TxnType.DEBIT, "Uber India Systems", "2468", "401234567895", PayMode.UPI),
        Case("AX-AXISBK", "Spent INR 2,100\nAxis Bank Card no. XX1357\n12-01-24 10:12:33 IST\nBIGBASKET\nAvl Lmt INR 48,900\nNot you? SMS BLOCK 1357 to 919951860002",
            210000, TxnType.DEBIT, "Bigbasket", "1357", null, PayMode.CARD),
        Case("VM-KOTAKB", "Sent Rs.250.00 from Kotak Bank AC X1122 to rapido@ybl on 12-01-24.UPI Ref 401234567896. Not you, https://kotak.com/KBANKT/Fraud",
            25000, TxnType.DEBIT, "Rapido", "1122", "401234567896", PayMode.UPI),
        Case("VM-KOTAKB", "Received Rs.750.00 in your Kotak Bank AC X1122 from suresh@oksbi on 12-01-24.UPI Ref:401234567897.",
            75000, TxnType.CREDIT, "Suresh", "1122", "401234567897", PayMode.UPI),
        Case("AD-SBICRD", "Rs.849.00 spent on your SBI Credit Card ending 3344 at NETFLIX on 12/01/24. Trxn. not done by you? Report at https://sbicard.com/Dispute",
            84900, TxnType.DEBIT, "Netflix", "3344", null, PayMode.CARD),
        Case("VM-PNBSMS", "Your A/c XX7788 has been debited for Rs.2000.00 on 12-01-2024 thru ATM withdrawal at MG ROAD. Aval Bal Rs.5432.10 -PNB",
            200000, TxnType.DEBIT, "ATM withdrawal", "7788", null, PayMode.ATM),
        Case("BP-BOBTXN", "Rs.640.00 Dr. from A/C XXXXXX9911 and Cr. to jio@paytm. Ref:401234567898. AvlBal:Rs12345.67(2024:01:12 10:12:33). Not you? Call 18005700-BOB",
            64000, TxnType.DEBIT, "Jio", "9911", "401234567898", PayMode.UPI),
        Case("VM-IDFCFB", "Your A/C XXXXX6655 is debited by INR 1,050.00 on 12/01/24 10:12. New balance: INR 20,111.00. UPI ref no 401234567899. Paid to BLINKIT",
            105000, TxnType.DEBIT, "Blinkit", "6655", "401234567899", PayMode.UPI),
        Case("AD-INDUSB", "Your IndusInd Bank Credit Card XX5566 has been credited with INR 499.00 towards refund from MYNTRA on 12-01-24.",
            49900, TxnType.CREDIT, "Myntra", "5566", null, PayMode.CARD),
        Case("VM-HDFCBK", "Update! INR 5,000.00 deposited in HDFC Bank A/c XX1234 on 12-JAN-24 for NEFT Cr-BARB0000123-RAVI KUMAR-401234. Avl bal INR 17,340.50.",
            500000, TxnType.CREDIT, "Ravi Kumar", "1234", null, null),
        Case("JM-PAYTMB", "Paid Rs.120 to Annapurna Tiffins from Paytm Balance. Updated Balance: Rs.880. Txn ID: 401234567800",
            12000, TxnType.DEBIT, "Annapurna Tiffins", null, "401234567800", null),
        Case("AD-ICICIB", "Dear Customer, Acct XX123 is credited with Rs 1,250.00 on 12-Jan-24 from Priya S. UPI:401234567801-ICICI Bank.",
            125000, TxnType.CREDIT, "Priya S", "123", "401234567801", PayMode.UPI),
        Case("VD-AXISBK", "Your Axis Bank Debit Card XX2468 was credited with refund of INR 299.00 on 12-01-24.",
            29900, TxnType.CREDIT, null, "2468", null, PayMode.CARD),
        Case("AD-HDFCBK", "Rs 350.00 debited from a/c **1234 on 12-01-24 to VPA dmart@hdfcbank(UPI Ref No 401234567802). Not you? Call on 18002586161 to report",
            35000, TxnType.DEBIT, "Dmart", "1234", "401234567802", PayMode.UPI),
        Case("VM-KOTAKB", "Txn of Rs 899.00 on Kotak Credit Card x7788 at DOMINOS PIZZA on 12/01/2024. Avl limit Rs 45000",
            89900, TxnType.DEBIT, "Dominos Pizza", "7788", null, PayMode.CARD),
        Case("AD-CANBNK", "Dear Customer, Rs.1500.00 has been debited from account **4455 to VPA 9876543210@ybl on 12-01-24. Your UPI transaction reference number is 401234567666.",
            150000, TxnType.DEBIT, "9876543210@ybl", "4455", "401234567666", PayMode.UPI),
    )

    @Test fun parsesRealWorldShapes() {
        val failures = ArrayList<String>()
        for (c in cases) {
            val p = SmsParser.parse(c.body, c.sender)
            if (p == null) { failures += "not parsed: ${c.body.take(60)}"; continue }
            if (p.amount != c.amount) failures += "amount ${p.amount} != ${c.amount}: ${c.body.take(60)}"
            if (p.type != c.type) failures += "type ${p.type} != ${c.type}: ${c.body.take(60)}"
            if (c.merchant != null && p.merchant != c.merchant) failures += "merchant '${p.merchant}' != '${c.merchant}': ${c.body.take(60)}"
            if (c.account != null && p.account != c.account) failures += "account ${p.account} != ${c.account}: ${c.body.take(60)}"
            if (c.ref != null && p.ref != c.ref) failures += "ref ${p.ref} != ${c.ref}: ${c.body.take(60)}"
            if (c.mode != null && p.mode != c.mode) failures += "mode ${p.mode} != ${c.mode}: ${c.body.take(60)}"
        }
        assertEquals(failures.joinToString("\n"), 0, failures.size)
    }

    @Test fun skipsTextsThatAreNotTransactions() {
        val skip = listOf(
            "123456 is your OTP for txn of Rs.500.00 at AMAZON on HDFC Bank Card x4321. Valid for 5 mins. Do not share.",
            "Your HDFC Bank Credit Card x4321 statement is generated. Total due Rs.12,345.00, Min due Rs.620.00, due date 01-Feb-24.",
            "Rs.499 will be debited from your A/c XX1234 on 15-01-24 towards NETFLIX mandate. -HDFC",
            "Your UPI transaction of Rs.500.00 to swiggy@icici has failed. Amount, if debited, will be refunded. Ref 401234567890",
            "ramesh@okaxis has requested money of Rs 300 from you on Google Pay. UPI collect request",
            "Congratulations! You are eligible for a pre-approved personal loan of up to Rs 5,00,000. Apply now: https://bank.example",
            "Get up to Rs 500 cashback on your next recharge! Limited period offer.",
            "Hi da, I paid 500 for the cab, send me your half",
            "Your A/c XX1234 balance is Rs.12,345.67 as on 12-01-24.",
            "Your transaction of Rs.2,000 at FLIPKART was declined due to insufficient balance. HDFC Bank card x4321",
        )
        for (s in skip) assertNull("should skip: $s", SmsParser.parse(s, "AD-HDFCBK"))
    }

    @Test fun ignoresBalanceAndLimitAmounts() {
        val p = SmsParser.parse("Avl Lmt INR 48,900. Spent INR 2,100 Axis Bank Card no. XX1357 at BIGBASKET", "AX-AXISBK")
        assertNotNull(p)
        assertEquals(210000L, p!!.amount)
    }

    @Test fun phoneNumberSenders() {
        assertEquals(true, SmsParser.isPhoneNumber("+919876543210"))
        assertEquals(true, SmsParser.isPhoneNumber("9876543210"))
        assertEquals(false, SmsParser.isPhoneNumber("VM-HDFCBK"))
        assertEquals(false, SmsParser.isPhoneNumber("JD-ICICIB-S"))
    }

    @Test fun cleansUpiIds() {
        assertEquals("Swiggy", SmsParser.cleanMerchant("swiggy@icici"))
        assertEquals("Ramesh K", SmsParser.cleanMerchant("ramesh.k@okaxis"))
        assertEquals("9876543210@ybl", SmsParser.cleanMerchant("9876543210@ybl"))
        assertEquals("Amazon", SmsParser.cleanMerchant("IND*Amazon"))
    }
}
