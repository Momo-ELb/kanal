package be.elbejjati.filezz.app.data

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Dons facultatifs (« Soutenir Filezz ») : produits intégrés consommables qui ne débloquent rien.
 * Google Play encaisse ; Filezz demande le paiement et dit merci. Partie JVM pure, testée par
 * `SupportTest` : l'ordre des dons, l'état de l'écran selon les réponses de Google Play.
 */
object SupportTips {
    /** Produits intégrés à créer dans la Play Console (achat unique, consommable). */
    val IDS = listOf("tip_small", "tip_medium", "tip_large")

    enum class Status { LOADING, READY, UNAVAILABLE }

    data class State(
        val status: Status = Status.LOADING,
        val tips: List<Tip> = emptyList(),
        /** Un paiement est passé : on dit merci. */
        val thanked: Boolean = false,
        /** Paiement commencé mais pas fini (espèces, virement…). */
        val pending: Boolean = false,
        val failed: Boolean = false,
    )

    /** Un don tel que Google Play le vend dans le pays et la devise de l'utilisateur. */
    data class Tip(val id: String, val price: String)

    /** Garde les dons connus, dans l'ordre de [IDS] (petit → grand), sans doublon. */
    fun <T> ordered(items: List<T>, id: (T) -> String): List<T> =
        items.filter { id(it) in IDS }.distinctBy(id).sortedBy { IDS.indexOf(id(it)) }

    /** Réponse de Google Play à la liste des produits. */
    fun loaded(state: State, ok: Boolean, tips: List<Tip>): State {
        val list = ordered(tips) { it.id }
        return state.copy(status = if (ok && list.isNotEmpty()) Status.READY else Status.UNAVAILABLE, tips = if (ok) list else emptyList())
    }

    fun setupFailed(state: State) = state.copy(status = Status.UNAVAILABLE)

    fun purchaseStarted(state: State, launched: Boolean) = state.copy(failed = !launched)

    /** Résultat d'achat : OK (achats à traiter), annulé par l'utilisateur, ou erreur. */
    fun purchaseResult(state: State, ok: Boolean, cancelled: Boolean): State = when {
        ok || cancelled -> state
        else -> state.copy(failed = true)
    }

    fun purchasePending(state: State) = state.copy(pending = true, failed = false)

    /** Achat consommé : il est confirmé auprès de Google et le même don peut être refait. */
    fun consumed(state: State) = state.copy(thanked = true, pending = false, failed = false)
}

class SupportBilling(context: Context) : PurchasesUpdatedListener {
    private val _state = MutableStateFlow(SupportTips.State())
    val state: StateFlow<SupportTips.State> = _state.asStateFlow()

    private val details = mutableMapOf<String, Pair<ProductDetails, String?>>()

    private val client = BillingClient.newBuilder(context.applicationContext)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    fun connect() {
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingResponseCode.OK) {
                    loadTips()
                    finishEarlierPurchases()
                } else {
                    _state.update(SupportTips::setupFailed)
                }
            }

            override fun onBillingServiceDisconnected() {
                // La reconnexion automatique est activée.
            }
        })
    }

    fun close() {
        runCatching { client.endConnection() }
    }

    fun buy(activity: Activity, tip: SupportTips.Tip) {
        val (product, offerToken) = details[tip.id] ?: return
        val params = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(product)
            .apply { offerToken?.let { setOfferToken(it) } }
            .build()
        val result = client.launchBillingFlow(
            activity,
            BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(params)).build(),
        )
        _state.update { SupportTips.purchaseStarted(it, result.responseCode == BillingResponseCode.OK) }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingResponseCode.OK -> purchases.orEmpty().forEach(::handle)
            BillingResponseCode.ITEM_ALREADY_OWNED -> finishEarlierPurchases()
            else -> _state.update {
                SupportTips.purchaseResult(it, ok = false, cancelled = result.responseCode == BillingResponseCode.USER_CANCELED)
            }
        }
    }

    private fun loadTips() {
        val products = SupportTips.IDS.map {
            QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(ProductType.INAPP).build()
        }
        val params = QueryProductDetailsParams.newBuilder().setProductList(products).build()
        client.queryProductDetailsAsync(params) { result, found ->
            val ok = result.responseCode == BillingResponseCode.OK
            val tips = if (!ok) emptyList() else found.productDetailsList.mapNotNull { product ->
                val offer = product.oneTimePurchaseOfferDetailsList?.firstOrNull() ?: return@mapNotNull null
                details[product.productId] = product to offer.offerToken
                SupportTips.Tip(product.productId, offer.formattedPrice)
            }
            _state.update { SupportTips.loaded(it, ok, tips) }
        }
    }

    /** Achats finis pendant que l'écran était fermé (paiement en attente, plantage…). */
    private fun finishEarlierPurchases() {
        val params = QueryPurchasesParams.newBuilder().setProductType(ProductType.INAPP).build()
        client.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode == BillingResponseCode.OK) purchases.forEach(::handle)
        }
    }

    private fun handle(purchase: Purchase) {
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PURCHASED -> {
                // Consommer confirme le paiement (sinon Google le rembourse au bout de 3 jours)
                // et permet de refaire le même don plus tard.
                val params = ConsumeParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
                client.consumeAsync(params) { result, _ ->
                    if (result.responseCode == BillingResponseCode.OK) _state.update(SupportTips::consumed)
                }
            }
            Purchase.PurchaseState.PENDING -> _state.update(SupportTips::purchasePending)
            else -> Unit
        }
    }
}
