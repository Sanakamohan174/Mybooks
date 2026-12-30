package com.bookshelf.expenses.core

import java.util.Locale

data class Category(val name: String, val color: Long, val icon: String)

/** Built-in categories and a guess from the merchant name. The user's own corrections win (see [guess]). */
object Categories {
    const val FOOD = "Food & dining"
    const val GROCERIES = "Groceries"
    const val TRANSPORT = "Transport"
    const val FUEL = "Fuel"
    const val SHOPPING = "Shopping"
    const val BILLS = "Bills & recharge"
    const val RENT = "Rent & home"
    const val ENTERTAINMENT = "Entertainment"
    const val HEALTH = "Health"
    const val TRAVEL = "Travel"
    const val EDUCATION = "Education"
    const val INVESTMENT = "Investments"
    const val TRANSFER = "Transfers"
    const val CASH = "Cash"
    const val PERSONAL = "Personal care"
    const val INCOME = "Income"
    const val OTHER = "Other"

    val all = listOf(
        Category(FOOD, 0xFFFF7043, "food"),
        Category(GROCERIES, 0xFF66BB6A, "groceries"),
        Category(TRANSPORT, 0xFF42A5F5, "transport"),
        Category(FUEL, 0xFF8D6E63, "fuel"),
        Category(SHOPPING, 0xFFAB47BC, "shopping"),
        Category(BILLS, 0xFF26A69A, "bills"),
        Category(RENT, 0xFF5C6BC0, "rent"),
        Category(ENTERTAINMENT, 0xFFEC407A, "entertainment"),
        Category(HEALTH, 0xFFEF5350, "health"),
        Category(TRAVEL, 0xFF29B6F6, "travel"),
        Category(EDUCATION, 0xFFFFCA28, "education"),
        Category(PERSONAL, 0xFFF48FB1, "personal"),
        Category(INVESTMENT, 0xFF9CCC65, "investment"),
        Category(TRANSFER, 0xFF78909C, "transfer"),
        Category(CASH, 0xFFA1887F, "cash"),
        Category(INCOME, 0xFF2E7D32, "income"),
        Category(OTHER, 0xFF90A4AE, "other"),
    )

    fun byName(name: String): Category = all.firstOrNull { it.name == name } ?: all.last()

    private val rules: List<Pair<String, Regex>> = listOf(
        FOOD to "swiggy|zomato|domino|pizza|mcdonald|kfc|burger|subway|starbucks|cafe|coffee|chai|tea |restaurant|biryani|hotel|dhaba|bakery|eatsure|box8|faasos|haldiram|barbeque|tiffin|kitchen|food|sweets|juice|ice cream|baskin|dunkin|wow momo",
        GROCERIES to "bigbasket|big basket|blinkit|zepto|grofers|dmart|d mart|more retail|reliance fresh|jiomart|instamart|spencer|nature'?s basket|supermarket|kirana|ratnadeep|vijetha|grocer|milk|dairy|vegetable|fruits|country delight|milkbasket",
        TRANSPORT to "uber|ola|rapido|metro|irctc rail|redbus|auto|cab|taxi|parking|fastag|toll|namma yatri|bmtc|tsrtc|apsrtc|ksrtc|blu ?smart",
        FUEL to "petrol|fuel|hpcl|bpcl|iocl|indian oil|bharat petroleum|hindustan petroleum|shell|nayara|reliance petro|filling station|service station",
        SHOPPING to "amazon|flipkart|myntra|ajio|meesho|nykaa|snapdeal|tata cliq|croma|reliance digital|decathlon|ikea|lifestyle|pantaloons|westside|zara|h&m|max fashion|shoppers stop|trends|lenskart|firstcry|mall|store|mart|fashion|footwear|bata",
        BILLS to "airtel|jio|vodafone|\\bvi\\b|bsnl|recharge|electricity|tsspdcl|apspdcl|bescom|tneb|msedcl|power|water bill|gas|indane|hp gas|bharat gas|broadband|act fibernet|hathway|tata play|dish ?tv|bill ?desk|billdesk|postpaid|prepaid|dth|insurance|lic|premium|emi|credit card bill|cred ",
        RENT to "rent|nobroker|housing|maintenance|society|landlord|urban company|urbanclap|plumber|electrician",
        ENTERTAINMENT to "netflix|hotstar|prime video|spotify|youtube|bookmyshow|pvr|inox|cinema|movie|gaana|jiosaavn|zee5|sonyliv|steam|playstation|xbox|google play|apple\\.com|game",
        HEALTH to "pharma|pharmacy|medical|medplus|apollo|1mg|netmeds|pharmeasy|hospital|clinic|diagnostic|lab|dr\\.? |doctor|dental|health|practo|cult\\.?fit|gym|fitness",
        TRAVEL to "makemytrip|goibibo|cleartrip|yatra|ixigo|irctc|indigo|air india|vistara|akasa|spicejet|airline|airport|oyo|airbnb|booking\\.com|agoda|trivago|resort|treebo|fabhotel|zostel",
        EDUCATION to "school|college|university|udemy|coursera|byju|unacademy|vedantu|books|kindle|tuition|fees|exam|upgrad|scaler",
        PERSONAL to "salon|parlour|spa|barber|grooming|cosmetic|beauty",
        INVESTMENT to "zerodha|groww|upstox|angel ?one|kuvera|coin|mutual fund|\\bsip\\b|nps|ppf|smallcase|indmoney|paytm money|dhan",
        CASH to "atm withdrawal|\\batm\\b|cash withdrawal",
    ).map { (c, p) -> c to Regex("(?i)($p)") }

    /** [learned] maps a merchant name (lower case) to the category the user picked for it before. */
    fun guess(merchant: String, type: TxnType, mode: PayMode, learned: Map<String, String> = emptyMap()): String {
        val key = merchant.lowercase(Locale.ROOT).trim()
        learned[key]?.let { return it }
        if (type == TxnType.CREDIT) return INCOME
        if (mode == PayMode.ATM) return CASH
        for ((cat, rx) in rules) if (rx.containsMatchIn(" $key ")) return cat
        // A plain phone number or a person's UPI ID is usually money sent to someone.
        if (Regex("^[0-9]{10}@").containsMatchIn(key)) return TRANSFER
        return OTHER
    }
}
