package app.plainoss.babymonitor.session

/**
 * The baby phone the parent's start screen offers, until the parent picks one: the only one listening; with none or
 * several listening, the one used last; with no history, the first paired. Asked again as the states come in.
 *
 * @param paired the paired baby phones' rooms, in pairing order
 * @param status how each stands (missing: not known yet)
 * @param last the room monitored last, if any
 */
fun preselectBabyPhone(paired: List<String>, status: Map<String, BabyPhoneStatus>, last: String?): String? =
    paired.filter { status[it] == BabyPhoneStatus.Listening }.singleOrNull()
        ?: last?.takeIf { it in paired }
        ?: paired.firstOrNull()
