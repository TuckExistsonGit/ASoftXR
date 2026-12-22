package com.asoft.ios;

import java.util.HashMap;
import java.util.Map;

/**
 * iOS 7's time zone data is IANA's 2014c: Istanbul still goes back to UTC+2 in winter there, Moscow is at UTC+4, and zones made since
 * do not exist. For a zone whose clock is no longer what iOS 7 thinks, {@link #of} names one of iOS 7's own that keeps the right
 * time (Istanbul: Asia/Riyadh, UTC+3 all year), so the clock is right and only the name of the place is another.
 *
 * The table compares 2014c as iOS 7.1.2 carries it with 2026f, every third day of the ten years from December 2026 (tools/ios7/zones7.py). Ten zones
 * have no zone of iOS 7's with the same clock (Cairo, Havana, Nuuk, Santiago, Scoresbysund, Gaza, Hebron, Tehran, Easter,
 * Norfolk): they stay as they are.
 */
final class Zones7 {
    private Zones7() {}

    private static final String TABLE = ""
            + "Africa/Abidjan=Africa/Casablanca,Africa/El_Aaiun;"
            + "Africa/Johannesburg=Africa/Juba,Africa/Khartoum,Africa/Windhoek,Europe/Kaliningrad;"
            + "America/Anchorage=America/Metlakatla;"
            + "America/Argentina/Buenos_Aires=America/Asuncion,America/Coyhaique,America/Montevideo,America/Punta_Arenas,"
            + "America/Sao_Paulo,Antarctica/Palmer;"
            + "America/Bogota=America/Cancun,America/Rainy_River,America/Winnipeg;"
            + "America/Boise=America/Ciudad_Juarez;"
            + "America/Chicago=America/Ojinaga;"
            + "America/Guatemala=America/Bahia_Banderas,America/Chihuahua,America/Edmonton,America/Inuvik,America/Merida,"
            + "America/Mexico_City,America/Monterrey,America/Yellowknife;"
            + "America/Los_Angeles=America/Santa_Isabel;"
            + "America/Phoenix=America/Dawson,America/Fort_Nelson,America/Mazatlan,America/Vancouver,America/Whitehorse;"
            + "America/Puerto_Rico=America/Campo_Grande,America/Caracas,America/Cuiaba;"
            + "Asia/Anadyr=Pacific/Fiji;"
            + "Asia/Bangkok=Asia/Barnaul,Asia/Krasnoyarsk,Asia/Tomsk;"
            + "Asia/Dhaka=Asia/Kashgar,Asia/Omsk,Asia/Urumqi;"
            + "Asia/Dubai=Asia/Baku,Europe/Astrakhan,Europe/Saratov,Europe/Ulyanovsk;"
            + "Asia/Karachi=Antarctica/Vostok,Asia/Almaty,Asia/Atyrau,Asia/Qostanay,Asia/Qyzylorda,Asia/Yekaterinburg;"
            + "Asia/Rangoon=Asia/Yangon;"
            + "Asia/Riyadh=Asia/Amman,Asia/Damascus,Asia/Istanbul,Europe/Istanbul,Europe/Kirov,Europe/Moscow,"
            + "Europe/Simferopol,Europe/Volgograd;"
            + "Asia/Singapore=Asia/Irkutsk;"
            + "Asia/Tokyo=Asia/Chita,Asia/Khandyga,Asia/Yakutsk;"
            + "Australia/Brisbane=Asia/Ust-Nera,Asia/Vladivostok;"
            + "Australia/Canberra=Antarctica/Macquarie;"
            + "Europe/Athens=Asia/Famagusta,Europe/Kyiv;"
            + "Pacific/Enderbury=Pacific/Apia,Pacific/Kanton;"
            + "Pacific/Noumea=Asia/Magadan,Asia/Srednekolymsk,Pacific/Bougainville;";

    private static final Map<String, String> MAP = new HashMap<>();

    static {
        for (String group : TABLE.split(";")) {
            int eq = group.indexOf('=');
            for (String zone : group.substring(eq + 1).split(",")) {
                MAP.put(zone, group.substring(0, eq));
            }
        }
    }

    /** The zone id to give iOS 7 for the phone's @zoneId: itself unless the table has another; null stays null. */
    static String of(String zoneId) {
        String other = MAP.get(zoneId);
        return other == null ? zoneId : other;
    }
}
