package com.cooperpay.gateway.zra

import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.CooperPayWebhookSigner
import com.cooperpay.shared.ZraVsdcDeviceInfo
import com.cooperpay.shared.ZraVsdcInitData
import com.cooperpay.shared.ZraVsdcInitRequest
import com.cooperpay.shared.ZraVsdcInitResponse
import com.cooperpay.shared.ZraVsdcMode
import com.cooperpay.shared.ZraVsdcSaveSalesData
import com.cooperpay.shared.ZraVsdcSaveSalesRequest
import com.cooperpay.shared.ZraVsdcSaveSalesResponse
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import java.io.Closeable
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.withTimeout

/**
 * Dual-mode ZRA Smart Invoice Virtual Sales Data Controller (VSDC / OSCU) client.
 *
 * - In [ZraVsdcMode.SANDBOX_SIMULATOR], executes deterministic local ZRA VSDC signing
 *   conforming to the official ZRA `/initializer/selectInitInfo` and `/trnsSales/saveSales` contracts.
 * - In [ZraVsdcMode.LIVE_VSDC_HTTP], transmits live JSON HTTP POST payloads directly to the
 *   merchant's certified ZRA VSDC server URL (e.g., `http://localhost:8088/zra-vsdc`).
 */
class ZraVsdcClient : Closeable {

    private val zraDateTimeFmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")

    private val httpClient: HttpClient by lazy {
        HttpClient(CIO) {
            expectSuccess = false
            engine {
                requestTimeout = 5_000
            }
        }
    }

    suspend fun selectInitInfo(
        mode: ZraVsdcMode,
        vsdcBaseUrl: String,
        request: ZraVsdcInitRequest,
    ): ZraVsdcInitResponse {
        if (vsdcBaseUrl.contains("simulate-offline", ignoreCase = true)) {
            throw IllegalStateException("ZRA VSDC server at '$vsdcBaseUrl' is temporarily unreachable (simulated offline).")
        }

        if (mode == ZraVsdcMode.LIVE_VSDC_HTTP) {
            val url = "${vsdcBaseUrl.trimEnd('/')}/initializer/selectInitInfo"
            val rawRequest = CooperPayJson.encodeToString(ZraVsdcInitRequest.serializer(), request)
            val rawResponse = withTimeout(5.seconds) {
                httpClient.post(url) {
                    contentType(ContentType.Application.Json)
                    setBody(rawRequest)
                }.bodyAsText()
            }
            return CooperPayJson.decodeFromString(ZraVsdcInitResponse.serializer(), rawResponse)
        }

        val nowZra = ZonedDateTime.now(ZoneOffset.UTC).format(zraDateTimeFmt)
        val seed = "${request.tpin}:${request.bhfId}:${request.dvcSrlNo}"
        val digest = CooperPayWebhookSigner.signPayload(seed, "cooperpay-zra-vsdc-sandbox").uppercase()
        val sdcId = "SDC${digest.take(10)}"
        val mrcNo = "MRC${request.bhfId}${digest.substring(10, 17)}"
        val cmcKey = "CMC${digest.substring(17, 49)}"

        return ZraVsdcInitResponse(
            resultCd = "000",
            resultMsg = "It is succeeded",
            resultDt = nowZra,
            data = ZraVsdcInitData(
                info = ZraVsdcDeviceInfo(
                    tpin = request.tpin,
                    bhfId = request.bhfId,
                    dvcSrlNo = request.dvcSrlNo,
                    sdcId = sdcId,
                    mrcNo = mrcNo,
                    cmcKey = cmcKey,
                    lastSaleInvcNo = 0L,
                    lastSaleRcptNo = 0L,
                ),
            ),
        )
    }

    suspend fun saveSales(
        mode: ZraVsdcMode,
        vsdcBaseUrl: String,
        device: StoredZraDevice,
        request: ZraVsdcSaveSalesRequest,
        nextReceiptNo: Long,
        attemptNumber: Int = 1,
    ): Pair<ZraVsdcSaveSalesResponse, String> {
        if (vsdcBaseUrl.contains("simulate-offline", ignoreCase = true)) {
            throw IllegalStateException("ZRA VSDC server at '$vsdcBaseUrl' is temporarily unreachable (simulated offline).")
        }
        if (mode == ZraVsdcMode.SANDBOX_SIMULATOR && attemptNumber == 1 &&
            request.custNm.contains("SIMULATE_VSDC_OFFLINE", ignoreCase = true)
        ) {
            throw IllegalStateException("ZRA VSDC server temporarily unreachable (simulated transient outage on attempt 1).")
        }

        val rawRequest = CooperPayJson.encodeToString(ZraVsdcSaveSalesRequest.serializer(), request)
        if (mode == ZraVsdcMode.LIVE_VSDC_HTTP) {
            val url = "${vsdcBaseUrl.trimEnd('/')}/trnsSales/saveSales"
            val rawResponse = withTimeout(5.seconds) {
                httpClient.post(url) {
                    contentType(ContentType.Application.Json)
                    if (!device.cmcKey.isNullOrBlank()) {
                        header("cmcKey", device.cmcKey)
                    }
                    setBody(rawRequest)
                }.bodyAsText()
            }
            val parsed = CooperPayJson.decodeFromString(ZraVsdcSaveSalesResponse.serializer(), rawResponse)
            return parsed to rawResponse
        }

        val nowZra = ZonedDateTime.now(ZoneOffset.UTC).format(zraDateTimeFmt)
        val cmcKey = device.cmcKey ?: "CMC_SANDBOX_FALLBACK"
        val sigSeed = "${request.tpin}|${request.bhfId}|${request.cisInvcNo}|${request.rcptTyCd}|${request.totAmt}|$nextReceiptNo"
        val hmacHex = CooperPayWebhookSigner.signPayload(sigSeed, cmcKey).uppercase()
        val rcptSign = hmacHex.take(16)
        val intrlData = hmacHex.substring(16, 42)
        val sdcId = device.sdcId ?: "SDC0010000001"
        val mrcNo = device.mrcNo ?: "MRC0000000001"
        val qrBase = vsdcBaseUrl.trimEnd('/').ifBlank { "https://sandbox-vsdc.zra.org.zm" }
        val qrUrl = "$qrBase/common/link/ebm/receipt/indexEbmData?Data=${request.tpin}${request.bhfId}$rcptSign"

        val response = ZraVsdcSaveSalesResponse(
            resultCd = "000",
            resultMsg = "It is succeeded",
            resultDt = nowZra,
            data = ZraVsdcSaveSalesData(
                rcptNo = nextReceiptNo,
                totRcptNo = nextReceiptNo,
                intrlData = intrlData,
                rcptSign = rcptSign,
                vsdcRcptPbctDate = nowZra,
                sdcId = sdcId,
                mrcNo = mrcNo,
                qrCodeUrl = qrUrl,
            ),
        )
        val rawResponse = CooperPayJson.encodeToString(ZraVsdcSaveSalesResponse.serializer(), response)
        return response to rawResponse
    }

    override fun close() {
        runCatching { httpClient.close() }
    }
}
