package dev.gavenda.yuuka.data.remote

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class MarketParsersTest {

    @Test
    fun `latestCloseDay respects 15-30 Manila cutoff and weekends`() {
        // 2026-11-23 is Monday. 07:00 UTC = 15:00 Manila (< 15:30 -> rolls back to Friday 2026-11-20)
        assertEquals("2026-11-20", PhisixClient.latestCloseDay(Instant.parse("2026-11-23T07:00:00Z")))
        // 07:35 UTC = 15:35 Manila (>= 15:30 -> stays Monday 2026-11-23)
        assertEquals("2026-11-23", PhisixClient.latestCloseDay(Instant.parse("2026-11-23T07:35:00Z")))
    }

    @Test
    fun `PSE Edge companyId and logoUrl extraction`() {
        val searchHtml = """<a href="#" onclick="cmDetail('123','456');return false;">TEL</a>"""
        assertEquals("123", PhisixClient.companyIdOf(searchHtml, "TEL"))
        assertNull(PhisixClient.companyIdOf(searchHtml, "BDO"))

        val companyHtml = """<img src="/clogo/abc_logo.jpg" alt="logo"/>"""
        assertEquals("https://edge.pse.com.ph/clogo/abc_logo.jpg", PhisixClient.logoUrlOf(companyHtml))
    }

    @Test
    fun `UITF NAVPU parser handles 4 and 6 decimal prices and peso tables only`() {
        assertEquals(19_423_725L, UitfClient.parseNavE4("1,942.3725"))
        assertEquals(8_409L, UitfClient.parseNavE4("0.840905"))
        assertEquals(8_410L, UitfClient.parseNavE4("0.840950"))
        assertNull(UitfClient.parseNavE4("----"))
        assertNull(UitfClient.parseNavE4("0"))

        val html = """
            <h3>Daily NAVPU as of Nov 23, 2026</h3>
            <select><option value='12'>BPI Wealth</option></select>
            <div class="table-title"><img src="images/icons/philippine-peso.png"/><h3>Equity Fund</h3></div>
            <tr><td><a href="fund.php?fund_id=101">BPI Equity Index</a></td><td>123.4567</td></tr>
            <div class="table-title"><img src="images/icons/us-dollar.png"/><h3>Dollar Bond</h3></div>
            <tr><td><a href="fund.php?fund_id=202">BPI USD Fund</a></td><td>50.1234</td></tr>
        """.trimIndent()

        assertEquals("2026-11-23", UitfClient.parseAsOf(html))
        assertEquals(listOf(UitfProvider(12, "BPI Wealth")), UitfClient.parseProviders(html))
        val navs = UitfClient.parseNavpus(html)
        assertEquals(1, navs.size)
        assertEquals("101", navs[0].fundId)
        assertEquals("BPI Equity Index", navs[0].name)
        assertEquals("Equity Fund", navs[0].classification)
        assertEquals(1_234_567L, navs[0].navE4)
    }
}
