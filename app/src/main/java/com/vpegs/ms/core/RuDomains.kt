package com.vpegs.ms.core

/**
 * Built-in Russian domains for split tunneling (direct / bypass VPN).
 * Seeded once on first install; user edits are preserved.
 */
object RuDomains {
    val DEFAULT: List<String> = listOf(
        // State
        "gosuslugi.ru", "www.gosuslugi.ru", "esia.gosuslugi.ru", "gu-st.ru",
        "nalog.gov.ru", "cbr.ru", "mos.ru", "www.mos.ru", "kremlin.ru",
        "government.ru", "pfr.gov.ru", "sfr.gov.ru", "rkn.gov.ru",
        // Marketplaces
        "ozon.ru", "www.ozon.ru", "wildberries.ru", "www.wildberries.ru", "wb.ru",
        "market.yandex.ru", "megamarket.ru", "www.megamarket.ru", "avito.ru", "www.avito.ru",
        "dns-shop.ru", "citilink.ru", "mvideo.ru", "eldorado.ru",
        // Education
        "dnevnik.ru", "www.dnevnik.ru", "edu.ru", "mos.ru", "eljur.ru",
        "uchi.ru", "foxford.ru", "sky.pro", "netology.ru",
        // Banks / payments
        "sberbank.ru", "online.sberbank.ru", "sber.ru", "tinkoff.ru", "www.tinkoff.ru",
        "tbank.ru", "vtb.ru", "online.vtb.ru", "alfabank.ru", "www.alfabank.ru",
        "gazprombank.ru", "raiffeisen.ru", "qiwi.com", "yookassa.ru", "pay.yandex.ru",
        // Delivery / daily
        "cdek.ru", "www.cdek.ru", "pochta.ru", "www.pochta.ru", "boxberry.ru",
        "dostavista.ru", "samokat.ru", "lavka.yandex.ru", "delivery-club.ru",
        "eda.yandex.ru", "vkusvill.ru", "perekrestok.ru", "5ka.ru", "magnit.ru",
        // Yandex / VK / Mail
        "yandex.ru", "ya.ru", "mail.yandex.ru", "disk.yandex.ru", "music.yandex.ru",
        "kinopoisk.ru", "vk.com", "m.vk.com", "vk.ru", "ok.ru", "mail.ru", "my.mail.ru",
        // Telecom / media
        "mts.ru", "megafon.ru", "beeline.ru", "tele2.ru", "rostel.ru",
        "ivi.ru", "okko.tv", "premier.one", "rutube.ru", "dzen.ru",
        // Other
        "hh.ru", "www.hh.ru", "auto.ru", "cian.ru", "2gis.ru", "maps.yandex.ru"
    ).distinct().sorted()
}
