package com.cooperpay.gateway

import com.cooperpay.gateway.auth.AuthRepository
import com.cooperpay.gateway.auth.AuthService
import com.cooperpay.gateway.auth.configureAuthRoutes
import com.cooperpay.gateway.collections.CallbackDispatcher
import com.cooperpay.gateway.collections.CollectionRepository
import com.cooperpay.gateway.collections.CollectionService
import com.cooperpay.gateway.collections.configureCollectionRoutes
import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.countries.configureCountriesRoutes
import com.cooperpay.gateway.db.DatabaseFactory
import com.cooperpay.gateway.errors.configureErrorCatalogRoutes
import com.cooperpay.gateway.payments.PaymentRepository
import com.cooperpay.gateway.payments.PaymentService
import com.cooperpay.gateway.payments.SandboxDemoSeeder
import com.cooperpay.gateway.payments.WebhookService
import com.cooperpay.gateway.payments.configurePaymentRoutes
import com.cooperpay.gateway.plugins.MaintenanceState
import com.cooperpay.gateway.plugins.configurePlugins
import com.cooperpay.gateway.providers.PaymentProvidersService
import com.cooperpay.gateway.providers.configurePaymentProvidersRoutes
import com.cooperpay.gateway.registration.MerchantRepository
import com.cooperpay.gateway.registration.RegistrationService
import com.cooperpay.gateway.registration.configureRegistrationRoutes
import com.cooperpay.gateway.security.GatewayRsaKeyManager
import com.cooperpay.gateway.wallets.WalletRepository
import com.cooperpay.gateway.wallets.WalletService
import com.cooperpay.gateway.wallets.configureWalletRoutes
import com.cooperpay.gateway.zra.ZraRepository
import com.cooperpay.gateway.zra.ZraSmartInvoiceService
import com.cooperpay.gateway.zra.ZraVsdcClient
import com.cooperpay.gateway.zra.configureZraSmartInvoiceRoutes
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

fun main() {
    val config = GatewayConfig.fromEnvironment()
    embeddedServer(
        factory = Netty,
        port = config.port,
        host = config.host,
        module = { cooperPayModule(config) },
    ).start(wait = true)
}

fun Application.cooperPayModule(config: GatewayConfig = GatewayConfig.fromEnvironment()) {
    val databaseFactory = DatabaseFactory(config)
    SandboxDemoSeeder.seedIfEnabled(databaseFactory, config)

    val maintenanceState = MaintenanceState(config)
    val rsaKeyManager = GatewayRsaKeyManager(config.rsaPrivateKeyPem)
    val merchantRepository = MerchantRepository(databaseFactory)
    val registrationService = RegistrationService(merchantRepository, config)
    val authRepository = AuthRepository(databaseFactory)
    val authService = AuthService(authRepository, config)
    val walletRepository = WalletRepository(databaseFactory)
    val walletService = WalletService(walletRepository)
    val paymentProvidersService = PaymentProvidersService()
    val zraRepository = ZraRepository(databaseFactory)
    val zraVsdcClient = ZraVsdcClient()
    val zraSmartInvoiceService = ZraSmartInvoiceService(zraRepository, zraVsdcClient)
    val collectionRepository = CollectionRepository(databaseFactory)
    val callbackDispatcher = CallbackDispatcher(collectionRepository, rsaKeyManager)
    val collectionService = CollectionService(
        repository = collectionRepository,
        walletRepository = walletRepository,
        callbackDispatcher = callbackDispatcher,
        rsaKeyManager = rsaKeyManager,
        zraSmartInvoiceService = zraSmartInvoiceService,
    )
    val paymentRepository = PaymentRepository(databaseFactory)
    val webhookService = WebhookService(paymentRepository)
    val paymentService = PaymentService(
        repository = paymentRepository,
        webhookService = webhookService,
        walletRepository = walletRepository,
        zraSmartInvoiceService = zraSmartInvoiceService,
    )

    monitor.subscribe(ApplicationStopped) {
        zraVsdcClient.close()
        callbackDispatcher.close()
        webhookService.close()
        databaseFactory.close()
    }

    configurePlugins(maintenanceState)
    configureRegistrationRoutes(
        config = config,
        databaseFactory = databaseFactory,
        maintenanceState = maintenanceState,
        registrationService = registrationService,
    )
    configureAuthRoutes(
        config = config,
        authService = authService,
    )
    configureCountriesRoutes()
    configureErrorCatalogRoutes(
        config = config,
        maintenanceState = maintenanceState,
    )
    configureWalletRoutes(
        authService = authService,
        walletService = walletService,
    )
    configurePaymentProvidersRoutes(
        authService = authService,
        paymentProvidersService = paymentProvidersService,
    )
    configureCollectionRoutes(
        authService = authService,
        collectionService = collectionService,
        rsaKeyManager = rsaKeyManager,
    )
    configureZraSmartInvoiceRoutes(
        authService = authService,
        zraService = zraSmartInvoiceService,
    )
    configurePaymentRoutes(
        authService = authService,
        paymentRepository = paymentRepository,
        paymentService = paymentService,
        webhookService = webhookService,
    )
}
