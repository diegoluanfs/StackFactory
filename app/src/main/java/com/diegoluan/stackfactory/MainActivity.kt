package com.diegoluan.stackfactory

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import com.diegoluan.lumis.CoreView
import com.diegoluan.lumis.CoreStatus
import com.diegoluan.lumis.CoreProfileCard
import com.diegoluan.lumis.LumisStoreCard
import com.diegoluan.lumis.LumisIsolation
import com.diegoluan.lumis.rememberCoreProfile
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.diegoluan.stackfactory.ads.DemoRewardedSnapshot
import com.diegoluan.stackfactory.ads.RewardedAdManager
import com.diegoluan.stackfactory.ads.AdManager
import com.diegoluan.stackfactory.ads.AdReleasePolicy
import com.diegoluan.stackfactory.integration.DebugIntegrationMode
import com.diegoluan.stackfactory.privacy.AudienceBand
import com.diegoluan.stackfactory.privacy.AudienceDialog
import com.diegoluan.stackfactory.privacy.AudienceStore
import com.diegoluan.stackfactory.privacy.AudiencePolicy
import com.google.android.gms.ads.RequestConfiguration
import com.diegoluan.stackfactory.ads.BannerAd
import com.diegoluan.stackfactory.ads.bannerHeightDp
import com.diegoluan.stackfactory.audio.GameAudioController
import com.diegoluan.stackfactory.checkin.FiveDayCheckInRepository
import com.diegoluan.stackfactory.checkin.CheckInState
import com.diegoluan.stackfactory.checkin.CheckInDashboard
import com.diegoluan.stackfactory.avatar.AvatarStudioScreen
import com.diegoluan.stackfactory.lumis.LumisRepository
import com.diegoluan.stackfactory.lumis.LumisSnapshot
import com.diegoluan.stackfactory.lumis.LumisWalletCard
import com.diegoluan.stackfactory.telemetry.StackTelemetry
import com.diegoluan.stackfactory.account.PrivacyCenterButton
import com.diegoluan.stackfactory.auth.StackAuthController
import com.diegoluan.stackfactory.auth.StackAuthGate
import com.diegoluan.stackfactory.telemetry.StatisticsConsentDialog
import com.diegoluan.stackfactory.cloud.PlayerProgressCloud
import com.diegoluan.stackfactory.playgames.PlayGamesController
import com.diegoluan.stackfactory.daily.DailyMission
import com.diegoluan.stackfactory.daily.DailyMissionManager
import com.diegoluan.stackfactory.game.GameScreen
import com.diegoluan.stackfactory.game.StackTechniqueButton
import com.diegoluan.stackfactory.notifications.MissionReminderScheduler
import com.diegoluan.stackfactory.ui.theme.StackFactoryTheme
import kotlinx.coroutines.delay
import com.google.android.gms.ads.AgeRestrictedTreatment
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.google.android.ump.ConsentInformation

private const val LOG_TAG = "StackFactory"

private inline fun optionalOperation(name: String, block: () -> Unit) {
    try {
        block()
    } catch (cancelled: java.util.concurrent.CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.w(LOG_TAG, "Optional operation failed: $name", error)
    }
}

/** Main-thread, demo-only diagnostics. No SDK state is set by the lab. */
internal data class DemoAdStartupSnapshot(
    val startupReady: Boolean, val initializingSdk: Boolean, val sdkInitialized: Boolean,
    val publisherIdDisabled: Boolean, val adsReady: Boolean,
    val consentRequested: Boolean, val uiActive: Boolean,
    val startupStage: String, val startupFailure: String?, val rewarded: DemoRewardedSnapshot?
)

open class MainActivity : ComponentActivity() {
    // Only the non-exported debug instrumentation activity overrides this.
    protected open fun isIsolatedGameplayLab(): Boolean = false
    private var controllersReady by mutableStateOf(false)
    private var preloadStage by mutableStateOf(0)
    private var preloadEnabled = false
    private var optionalStartupReady = false
    private var optionalServicesStarted = false
    private var optionalRemoteServicesStarted = false
    private var consentRequested = false
    private var privacyFormActive = false
    private var adsConsentConfirmed = false
    private var updateRequestPending = false
    private var updateFlowActive = false
    private val stackAuthControllerDelegate = lazy { StackAuthController(this) }
    private val stackAuthController by stackAuthControllerDelegate
    private lateinit var rewardedAdManager: RewardedAdManager
    private lateinit var adManager: AdManager
    private lateinit var audioController: GameAudioController
    private lateinit var playGamesController: PlayGamesController
    private val playGamesUiLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { /* A UI é gerenciada pelo Google Play Games. */ }
    private var audienceBand by mutableStateOf(AudienceBand.UNSET)
    private var agePromptVisible by mutableStateOf(false)
    private var adsReady by mutableStateOf(false)
    private var privacyRequired by mutableStateOf(false)
    private var initializingAds = false
    private var adsInitialized = false
    private var publisherIdDisabled = false
    private var releaseAdPrivacyConfigured = false
    @Volatile private var adPrivacyGeneration = 0L
    // Main-thread diagnostic state. Only the isolated demo lab can read it.
    private var adStartupStage = "not_started"
    private var adStartupFailure: String? = null

    internal fun demoAdSnapshot(): DemoAdStartupSnapshot {
        check(isIsolatedGameplayLab() && AdReleasePolicy.isDemo(this)) { "Demo lab only" }
        return DemoAdStartupSnapshot(
            optionalStartupReady, initializingAds, adsInitialized, publisherIdDisabled, adsReady,
            consentRequested, isUiActive(), adStartupStage, adStartupFailure,
            if (::rewardedAdManager.isInitialized) rewardedAdManager.demoSnapshot() else null
        )
    }

    private val inAppUpdateManager by lazy { AppUpdateManagerFactory.create(this) }
    private val updateLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        updateFlowActive = false
        if (result.resultCode != RESULT_OK) {
            Log.i(LOG_TAG, "Atualização não concluída: código ${result.resultCode}")
            // O Google Play pode permitir que o usuário recuse a atualização.
            // Não repetimos a solicitação em loop.
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugIntegrationMode.configure(this, intent.getBooleanExtra(DebugIntegrationMode.EXTRA_ADS, false),
            intent.getBooleanExtra(DebugIntegrationMode.EXTRA_TELEMETRY, false),
            intent.getBooleanExtra(DebugIntegrationMode.EXTRA_FIREBASE, false))
        audienceBand = AudienceStore.read(this)
        val ageScreenEnabled = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0 ||
            DebugIntegrationMode.firebase(this)
        agePromptVisible = ageScreenEnabled && audienceBand == AudienceBand.UNSET
        // Do not install production App Check in the isolated debug lab.
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) {
            optionalOperation("Lumis App Check") { com.diegoluan.lumis.initializeLumisAppCheck(this) }
        }
        preloadEnabled = com.diegoluan.stackfactory.game.SpritePreloader.enabled(this)
        // Install the native window before optional SDKs can open their own UI.
        setContent {
            StackFactoryTheme {
                LaunchedEffect(Unit) {
                    androidx.compose.runtime.withFrameNanos { }
                    androidx.compose.runtime.withFrameNanos { }
                    if (isFinishing || isDestroyed) return@LaunchedEffect
                    if (preloadEnabled) {
                        preloadStage = 1
                        com.diegoluan.stackfactory.game.SpritePreloader.warm(this@MainActivity)
                        if (isFinishing || isDestroyed) return@LaunchedEffect
                        preloadStage = 2
                        androidx.compose.runtime.withFrameNanos { }
                    }
                    initializeControllers()
                    preloadStage = 3
                    controllersReady = true
                    androidx.compose.runtime.withFrameNanos { }
                    androidx.compose.runtime.withFrameNanos { }
                    if (isFinishing || isDestroyed) return@LaunchedEffect
                    optionalStartupReady = true
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        optionalOperation("telemetry foreground") { StackTelemetry.onForeground(this@MainActivity) }
                    }
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        startOptionalServices()
                    }
                }
                if (controllersReady && agePromptVisible) {
                    AudienceDialog { band ->
                        if (applyAudience(band)) agePromptVisible = false
                    }
                }
                if (controllersReady && (!ageScreenEnabled || audienceBand != AudienceBand.UNSET)) {
                    val gameContent: @Composable () -> Unit = {
                        key(stackAuthController.user?.uid) {
                        StackFactoryApp(
                            authController = stackAuthController,
                            adManager = adManager,
                            rewardedAdManager = rewardedAdManager,
                            audioController = audioController,
                            playGamesController = playGamesController,
                            adsReady = adsReady,
                            privacyRequired = privacyRequired,
                            onPrivacyOptions = { showPrivacyOptions() },
                            audienceBand = audienceBand,
                            onReviewAge = if (ageScreenEnabled) ({ agePromptVisible = true }) else null
                        )
                        }
                    }
                    if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
                        isIsolatedGameplayLab()) gameContent()
                    else StackAuthGate(stackAuthController, content = gameContent)
                } else {
                    if (preloadEnabled) {
                        com.diegoluan.stackfactory.game.PreloadScreen(preloadStage)
                    } else Box(
                        Modifier.fillMaxSize().background(Color(0xFF080C20)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("STACK FACTORY", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            com.diegoluan.stackfactory.game.SpritePreloader.trim()
        }
    }

    private fun initializeControllers() {
        audioController = GameAudioController(this)
        adManager = AdManager(this,
            onAdStarted = { optionalOperation("audio pause") { audioController.pauseForAd() } },
            onAdFinished = { optionalOperation("audio resume") { audioController.resumeAfterAd() } }
        )
        rewardedAdManager = RewardedAdManager(this,
            onAdStarted = { optionalOperation("audio pause") { audioController.pauseForAd() } },
            onAdFinished = { optionalOperation("audio resume") { audioController.resumeAfterAd() } }
        )
        playGamesController = PlayGamesController(this) { intent ->
            if (isUiActive()) optionalOperation("Play Games UI") { playGamesUiLauncher.launch(intent) }
        }
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            optionalOperation("audio resume") { audioController.onResume() }
        }
    }

    private fun isUiActive(): Boolean = !isFinishing && !isDestroyed &&
        lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    private fun startOptionalServices() {
        if (!optionalStartupReady || !isUiActive()) return
        if (!optionalServicesStarted) {
            optionalServicesStarted = true
            optionalOperation("mission reminders") { MissionReminderScheduler.schedule(this) }
        }
        if (AudienceStore.permitsOptionalRemote(this)) {
            if (!optionalRemoteServicesStarted) {
                optionalRemoteServicesStarted = true
                optionalOperation("referral") {
                    com.diegoluan.stackfactory.referral.ReferralAttribution.captureFromGooglePlay(this, intent)
                }
                optionalOperation("Play Games initialization") { playGamesController.initialize() }
            }
            optionalOperation("Play Games refresh") { playGamesController.refreshAuthentication() }
        }
        requestAdsConsent()
        checkForPlayUpdate()
    }

    /** Recover only an update that is already in progress. */
    private fun checkForPlayUpdate() {
        // Stability release: do not open NEW immediate update flows at startup.
        // Only recover an already-started immediate update.
        if (!isUiActive() || updateRequestPending || updateFlowActive) return
        optionalOperation("Play update query") {
            val task = inAppUpdateManager.appUpdateInfo
            updateRequestPending = true
            task.addOnCompleteListener { result ->
                updateRequestPending = false
                if (isUiActive() && result.isSuccessful && !updateFlowActive) {
                    optionalOperation("resume Play update") {
                        val info = result.result ?: return@addOnCompleteListener
                        if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
                            updateFlowActive = inAppUpdateManager.startUpdateFlowForResult(
                                info, updateLauncher,
                                AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build()
                            )
                        }
                    }
                }
            }
        }
    }

    /** Retoma atualização imediata iniciada anteriormente, se interrompida. */
    override fun onResume() {
        super.onResume()
        if (::audioController.isInitialized) optionalOperation("audio resume") { audioController.onResume() }
        // Lifecycle reaches RESUMED after the Activity callback returns.
        if (optionalStartupReady) android.os.Handler(android.os.Looper.getMainLooper()).post {
            startOptionalServices()
        }
    }

    override fun onStart() {
        super.onStart()
        if (optionalStartupReady) optionalOperation("telemetry foreground") { StackTelemetry.onForeground(this) }
    }

    override fun onStop() {
        if (optionalStartupReady) optionalOperation("telemetry background") { StackTelemetry.onBackground(this) }
        super.onStop()
    }

    override fun onPause() {
        if (::audioController.isInitialized) optionalOperation("audio pause") { audioController.onPause() }
        super.onPause()
    }

    override fun onDestroy() {
        if (stackAuthControllerDelegate.isInitialized()) {
            optionalOperation("auth release") { stackAuthController.close() }
        }
        disableAds()
        if (::audioController.isInitialized) optionalOperation("audio release") { audioController.release() }
        super.onDestroy()
    }

    private fun applyAudience(band: AudienceBand): Boolean {
        val previous = audienceBand
        if (!AudienceStore.save(this, band)) return false
        audienceBand = band
        if (previous != band) {
            // A new age declaration never silently inherits an Analytics permission.
            optionalOperation("audience privacy") { StackTelemetry.setEnabled(this, false) }
            adsConsentConfirmed = false
            consentRequested = false
            disableAds()
            privacyRequired = false
            if (!AudienceStore.permitsOptionalRemote(this)) {
                optionalRemoteServicesStarted = false
                if (::playGamesController.isInitialized) playGamesController.resetLocalAuthentication()
            }
            if (optionalStartupReady && isUiActive()) startOptionalServices()
        }
        return true
    }

    private fun requestAdsConsent() {
        if (!AdReleasePolicy.approved(this)) { disableAds(); return }
        if (!isUiActive() || consentRequested) return
        consentRequested = true
        if (AdReleasePolicy.isDemo(this)) {
            privacyRequired = false
            updateAdsAvailability()
            return
        }
        try {
            val info = UserMessagingPlatform.getConsentInformation(this)
            val params = ConsentRequestParameters.Builder().build()
            val generation = adPrivacyGeneration
            info.requestConsentInfoUpdate(this, params, {
                if (generation != adPrivacyGeneration) return@requestConsentInfoUpdate
                if (!AdReleasePolicy.approved(this)) {
                    consentRequested = false
                    adsConsentConfirmed = false
                    disableAds()
                } else if (!isUiActive()) {
                    consentRequested = false
                } else {
                    try {
                        updatePrivacyOptions()
                        UserMessagingPlatform.loadAndShowConsentFormIfRequired(this) { formError ->
                            if (generation == adPrivacyGeneration && !isFinishing && !isDestroyed) {
                                optionalOperation("privacy status") { updatePrivacyOptions() }
                                adsConsentConfirmed = formError == null && AdReleasePolicy.approved(this)
                                if (adsConsentConfirmed) updateAdsAvailability()
                                else disableAds()
                            }
                        }
                    } catch (error: Exception) {
                        Log.w(LOG_TAG, "Consent form unavailable", error)
                        disableAds()
                    }
                }
            }, { error ->
                Log.w(LOG_TAG, "UMP: ${error.message}")
                // Do not initiate ads when this session's consent refresh fails.
                if (generation == adPrivacyGeneration && !isFinishing && !isDestroyed) {
                    consentRequested = false
                    adsConsentConfirmed = false
                    optionalOperation("privacy status") { updatePrivacyOptions() }
                    disableAds()
                }
            })
        } catch (error: Exception) {
            consentRequested = false
            adsConsentConfirmed = false
            Log.w(LOG_TAG, "Consent initialization failed", error)
            disableAds()
        }
    }

    private fun updatePrivacyOptions() {
        val info = UserMessagingPlatform.getConsentInformation(this)
        privacyRequired = info.privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    private fun showPrivacyOptions() {
        if (AdReleasePolicy.isDemo(this)) return
        if (!AdReleasePolicy.approved(this)) { disableAds(); return }
        if (!isUiActive() || privacyFormActive) return
        privacyFormActive = true
        adsConsentConfirmed = false
        disableAds()
        val generation = adPrivacyGeneration
        try {
            UserMessagingPlatform.showPrivacyOptionsForm(this) { error ->
                privacyFormActive = false
                if (generation == adPrivacyGeneration && !isFinishing && !isDestroyed) {
                    optionalOperation("privacy status") { updatePrivacyOptions() }
                    adsConsentConfirmed = error == null && AdReleasePolicy.approved(this)
                    if (adsConsentConfirmed) updateAdsAvailability()
                    else Log.w(LOG_TAG, "UMP: ${error?.message}")
                }
            }
        } catch (error: Exception) {
            privacyFormActive = false
            Log.w(LOG_TAG, "Privacy form unavailable", error)
        }
    }

    private fun disableAds() {
        adPrivacyGeneration++
        adsReady = false
        optionalOperation("clear interstitial") { if (::adManager.isInitialized) adManager.clear() }
        optionalOperation("clear rewarded") { if (::rewardedAdManager.isInitialized) rewardedAdManager.clear() }
        // Do not touch an unused SDK on a fresh underage/unknown-age session.
        // If release ads were configured previously, apply the most restrictive
        // treatment before another session can make any requests.
        if (releaseAdPrivacyConfigured) {
            optionalOperation("restrict ad identifier") {
                MobileAds.setRequestConfiguration(MobileAds.getRequestConfiguration().toBuilder()
                    .setAgeRestrictedTreatment(AgeRestrictedTreatment.CHILD)
                    .setPublisherPrivacyPersonalizationState(RequestConfiguration.PublisherPrivacyPersonalizationState.DISABLED)
                    .build())
            }
        }
    }

    private fun failAdStartup(stage: String, reason: String) {
        initializingAds = false
        adStartupStage = stage
        adStartupFailure = reason
        // Remain disabled; retry only on a later normal lifecycle/consent opportunity.
        consentRequested = false
        Log.w(LOG_TAG, "Ad startup failed at $stage: $reason")
        disableAds()
    }

    private fun updateAdsAvailability() {
        val mode = AdReleasePolicy.mode(this)
        if (mode == AdReleasePolicy.Mode.OFF) { disableAds(); return }
        val demo = mode == AdReleasePolicy.Mode.DEMO
        if (isFinishing || isDestroyed || privacyFormActive || (!demo && !adsConsentConfirmed)) return
        try {
            val sdkAllowsAds = demo || UserMessagingPlatform.getConsentInformation(this).canRequestAds()
            val allowAdvertisingId = AdReleasePolicy.advertisingIdAllowed(
                mode, AudienceStore.permitsOptionalRemote(this), adsConsentConfirmed, sdkAllowsAds
            )
            if (!demo && !allowAdvertisingId) { disableAds(); return }
            if (adsReady || initializingAds) return
            adStartupStage = "request_configuration"
            // Keep contextual ads and content rating G; UMP determines which ad
            // serving mode is permitted. Do not turn on personalized advertising.
            // Only a consent-eligible adult release session may remove the ID restriction.
            releaseAdPrivacyConfigured = !demo
            MobileAds.setRequestConfiguration(MobileAds.getRequestConfiguration().toBuilder()
                .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_G)
                .setAgeRestrictedTreatment(
                    if (demo || allowAdvertisingId) AgeRestrictedTreatment.UNSPECIFIED
                    else AgeRestrictedTreatment.CHILD
                )
                .setPublisherPrivacyPersonalizationState(RequestConfiguration.PublisherPrivacyPersonalizationState.DISABLED)
                .build())
            if (!adsInitialized) {
                initializingAds = true
                adStartupFailure = null
                adStartupStage = "initializing_sdk"
                val generation = adPrivacyGeneration
                Thread {
                    try {
                        // A privacy or audience change can cancel scheduled initialization.
                        if (generation != adPrivacyGeneration || AdReleasePolicy.mode(this@MainActivity) != mode) {
                            runOnUiThread {
                                initializingAds = false
                                if (!isDestroyed && !isFinishing) updateAdsAvailability()
                            }
                            return@Thread
                        }
                        MobileAds.initialize(applicationContext) {
                            runOnUiThread {
                                initializingAds = false
                                if (!isFinishing && !isDestroyed) {
                                    adsInitialized = true
                                    adStartupStage = "sdk_initialized"
                                    updateAdsAvailability()
                                }
                            }
                        }
                    } catch (error: Exception) {
                        Log.w(LOG_TAG, "Mobile Ads initialization failed", error)
                        runOnUiThread {
                            if (!isDestroyed && !isFinishing) {
                                failAdStartup("initializing_sdk", error.javaClass.simpleName)
                            } else {
                                initializingAds = false
                            }
                        }
                    }
                }.start()
                return
            }
            if (adsReady) return
            adStartupFailure = null
            // Google requires MobileAds.initialize() before this API. Fail closed
            // if the privacy choice cannot be persisted; never load ads first.
            if (!publisherIdDisabled) {
                adStartupStage = "publisher_privacy"
                if (!MobileAds.putPublisherFirstPartyIdEnabled(false)) {
                    failAdStartup("publisher_privacy", "choice_not_persisted")
                    return
                }
                publisherIdDisabled = true
            }
            adStartupStage = "loading_ads"
            adManager.loadInterstitial()
            rewardedAdManager.load()
            adsReady = true
            adStartupStage = "ads_ready"
        } catch (error: Exception) {
            Log.w(LOG_TAG, "Ads unavailable", error)
            failAdStartup(adStartupStage, error.javaClass.simpleName)
        }
    }
}

@Composable
private fun StackFactoryApp(
    authController: StackAuthController,
    adManager: AdManager,
    rewardedAdManager: RewardedAdManager,
    audioController: GameAudioController,
    playGamesController: PlayGamesController,
    adsReady: Boolean,
    privacyRequired: Boolean,
    onPrivacyOptions: () -> Unit,
    audienceBand: AudienceBand,
    onReviewAge: (() -> Unit)?
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cloudProgress = remember(context) { PlayerProgressCloud(context) }
    val signedUid = authController.user?.uid
    val universalUid = authController.user?.takeUnless { it.isAnonymous }?.uid
    val (coreView, refreshCore) = rememberCoreProfile(universalUid, "stackfactory")
    // Backup and high-score recovery run in the background; the player is
    // never asked to start or monitor cloud synchronization manually.
    LaunchedEffect(signedUid) {
        optionalOperation("authenticated telemetry foreground") { StackTelemetry.onForeground(context) }
        optionalOperation("resume account telemetry deletion") { StackTelemetry.onIdentityAvailable(context) }
        signedUid?.let { uid ->
            runCatching { cloudProgress.schedule(uid) }
                .onFailure { Log.w("StackProgress", "Could not schedule cloud backup", it) }
            runCatching {
                cloudProgress.restoreHighScore(uid) { result ->
                    Log.d("StackProgress", "Automatic record recovery: $result")
                }
            }.onFailure { Log.w("StackProgress", "Could not request record recovery", it) }
        }
    }
    val optionalRemoteAllowed = AudiencePolicy.optionalRemoteAllowed(audienceBand)
    LaunchedEffect(signedUid, optionalRemoteAllowed) {
        if (optionalRemoteAllowed && signedUid != null) {
            optionalOperation("authenticated referral") {
                com.diegoluan.stackfactory.referral.ReferralAttribution.onAuthenticated(context, signedUid)
            }
        }
    }
    val missionManager = remember(context) { DailyMissionManager(context) }
    val checkInRepo = remember(context) { FiveDayCheckInRepository(context) }
    var checkInState by remember(checkInRepo) { mutableStateOf(checkInRepo.current()) }
    val lumisRepo = remember(context, signedUid) { LumisRepository(context, LumisIsolation.localWallet(signedUid)) }
    var lumisState by remember(lumisRepo) {
        mutableStateOf(lumisRepo.snapshot(checkInState.dayKey))
    }
    DisposableEffect(lumisRepo, cloudProgress) {
        onDispose {
            optionalOperation("close wallet database") { lumisRepo.close() }
            optionalOperation("close progress database") { cloudProgress.close() }
        }
    }

    var playing by remember { mutableStateOf(false) }
    var avatarOpen by remember { mutableStateOf(false) }
    var telemetryEnabled by remember(audienceBand) { mutableStateOf(StackTelemetry.isEnabled(context)) }
    val telemetryCollectionApproved = StackTelemetry.isCollectionApproved(context)
    var statisticsOffer by remember(audienceBand) { mutableStateOf(StackTelemetry.shouldOfferConsent(context)) }
    var telemetryStoredOptIn by remember(audienceBand) { mutableStateOf(StackTelemetry.hasStoredOptIn(context)) }
    var musicEnabled by remember { mutableStateOf(audioController.musicEnabled) }
    var effectsEnabled by remember { mutableStateOf(audioController.effectsEnabled) }
    var mission by remember(missionManager) { mutableStateOf(missionManager.today()) }
    var streak by remember(missionManager) { mutableIntStateOf(missionManager.streak()) }
    // O Android controla a permissão de notificações. A solicitação é feita
    // somente uma vez pelo aplicativo, ao tocar em JOGAR, sem bloquear o jogo.
    val permissionPrefs = remember(context) {
        context.getSharedPreferences("stack_factory_notification_permission", Context.MODE_PRIVATE)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        Log.d(LOG_TAG, "Permissão de notificações concedida: $granted")
        // O WorkManager já agenda os lembretes; o Android controla a exibição.
    }

    fun refreshMission(includeWallet: Boolean = true) {
        mission = missionManager.today()
        streak = missionManager.streak()
        checkInState = checkInRepo.current()
        // Wallet is only rendered in StartScreen. Actual awards still update it
        // synchronously, and menu/resume/periodic refreshes still read SQLite.
        if (includeWallet) lumisState = lumisRepo.snapshot(checkInState.dayKey)
    }

    fun startGame() {
        runCatching { cloudProgress.beginGame(signedUid) }
            .onFailure { Log.w(LOG_TAG, "Falha local ao iniciar backup", it) }
        optionalOperation("StackTelemetry.gameStarted") { StackTelemetry.gameStarted(context) }
        playing = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED &&
            !permissionPrefs.getBoolean("requested", false)
        ) {
            permissionPrefs.edit().putBoolean("requested", true).apply()
            optionalOperation("permissionLauncher.launch") { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    // Atualiza os dados quando o usuário volta ao aplicativo.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshMission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Garante a troca da missão se o aplicativo permanecer aberto à meia-noite.
    LaunchedEffect(missionManager) {
        while (true) {
            refreshMission()
            delay(60_000L)
        }
    }

    if (playing) {
        GameScreen(
            onMissionUpdated = { refreshMission(includeWallet = false) },
            onBackToMenu = {
                refreshMission()
                runCatching { cloudProgress.schedule(signedUid) }
                playing = false
            },
            onGameFinished = { finalScore ->
                runCatching { cloudProgress.finishGame(signedUid, finalScore) }
                    .onFailure { Log.w(LOG_TAG, "Falha local ao salvar partida", it) }
                optionalOperation("StackTelemetry.gameFinished") { StackTelemetry.gameFinished(context, finalScore) }
                optionalOperation("adManager.recordGameFinished") { adManager.recordGameFinished() }
                optionalOperation("playGamesController.onGameFinished") { playGamesController.onGameFinished(finalScore) }
            },
            onScoreChanged = { currentScore ->
                optionalOperation("StackTelemetry.scoreChanged") { StackTelemetry.scoreChanged(context, currentScore) }
                checkInState = checkInRepo.onScoreChanged(currentScore)
                // A tela do jogo continua intacta. Concede apenas nos marcos de
                // 40, 75 e 100 pontos, sempre com idempotencia no banco local.
                if (currentScore == 40 || currentScore == 75 || currentScore == 100) {
                    try {
                        val previousBalance = lumisState.balanceUnits
                        lumisState = lumisRepo.awardForProgress(checkInState)
                        val earnedUnits = (lumisState.balanceUnits - previousBalance)
                            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                        optionalOperation("StackTelemetry.lumisGranted") { StackTelemetry.lumisGranted(context, earnedUnits) }
                        cloudProgress.schedule(signedUid)
                    } catch (error: Exception) {
                        Log.e(LOG_TAG, "Falha ao registrar recompensa Lumis", error)
                    }
                }
            },
            onBlockPlaced = { optionalOperation("audioController.playBlockImpact") { audioController.playBlockImpact() } },
            onGameRestarted = {
                runCatching { cloudProgress.beginGame(signedUid) }
                optionalOperation("StackTelemetry.gameStarted") { StackTelemetry.gameStarted(context) }
            },
            onSkillSelected = { skill -> optionalOperation("StackTelemetry.skillSelected") { StackTelemetry.skillSelected(context, skill) } },
            onRewardedRecovery = { earned ->
                if (adsReady) {
                    rewardedAdManager.show(
                        onEarned = {
                            optionalOperation("StackTelemetry.revived") { StackTelemetry.revived(context) }
                            earned()
                        },
                        onUnavailable = {
                            android.widget.Toast.makeText(
                                context, "Vídeo indisponível no momento. Tente novamente.",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    )
                } else {
                    android.widget.Toast.makeText(
                        context, "Vídeo indisponível no momento.",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onProceedAfterGameOver = { action ->
                if (adsReady) adManager.showIfDue(action) else action()
            }
        )
    } else if (avatarOpen) {
        AvatarStudioScreen(
            repository = lumisRepo,
            dayKey = { checkInRepo.current().dayKey },
            onClose = { refreshMission(); avatarOpen = false }
        )
    } else {
        StartScreen(
            accountLabel = when {
                authController.user?.isAnonymous == true -> "Visitante • dados locais preservados"
                authController.user != null -> authController.user?.email ?: "Conta Google conectada"
                else -> "Conta não conectada"
            },
            accountBusy = authController.busy,
            accountError = authController.error,
            accountCollision = authController.accountCollision,
            referralUid = signedUid,
            referralAllowed = optionalRemoteAllowed,
            guestAccount = authController.user?.isAnonymous == true,
            onGoogleAuth = { authController.signInWithGoogle() },
            onConnectAccount = { authController.showLogin() },
            onAccountSignOut = { authController.signOut() },
            onEnterExistingGoogle = { authController.enterExistingGoogleAccount() },
            onDismissCollision = { authController.dismissCollision() },
            mission = mission,
            streak = streak,
            checkInState = checkInState,
            lumisState = lumisState,
            coreView = coreView,
            onCoreRefresh = refreshCore,
            playGamesAvailable = optionalRemoteAllowed && playGamesController.configured,
            playGamesConnected = playGamesController.authenticated,
            showLeaderboard = playGamesController.hasLeaderboard,
            showAchievements = playGamesController.hasAchievements,
            onPlayGamesSignIn = { optionalOperation("playGamesController.requestSignIn") { playGamesController.requestSignIn() } },
            onShowLeaderboard = { optionalOperation("playGamesController.showLeaderboard") { playGamesController.showLeaderboard() } },
            onShowAchievements = { optionalOperation("playGamesController.showAchievements") { playGamesController.showAchievements() } },
            onStartGame = { startGame() },
            onOpenAvatar = { avatarOpen = true },
            telemetryEnabled = telemetryEnabled,
            telemetryCollectionApproved = telemetryCollectionApproved,
            telemetryStoredOptIn = telemetryStoredOptIn,
            onTelemetryToggle = {
                val requested = telemetryCollectionApproved && !telemetryEnabled
                optionalOperation("telemetry preference") {
                    if (telemetryCollectionApproved) StackTelemetry.recordConsentChoice(context, requested)
                    else StackTelemetry.setEnabled(context, false)
                }
                telemetryEnabled = StackTelemetry.isEnabled(context)
                telemetryStoredOptIn = StackTelemetry.hasStoredOptIn(context)
            },
            showBanner = adsReady,
            showPrivacyOptions = privacyRequired,
            onPrivacyOptions = onPrivacyOptions,
            onReviewAge = onReviewAge,
            musicEnabled = musicEnabled,
            effectsEnabled = effectsEnabled,
            onMusicToggle = {
                musicEnabled = !musicEnabled
                optionalOperation("audioController.setMusicEnabled") { audioController.setMusicEnabled(musicEnabled) }
            },
            onEffectsToggle = {
                effectsEnabled = !effectsEnabled
                optionalOperation("audioController.setEffectsEnabled") { audioController.setEffectsEnabled(effectsEnabled) }
            }
        )
    }
    if (statisticsOffer && telemetryCollectionApproved) {
        StatisticsConsentDialog { enabled ->
            optionalOperation("statistics consent") { StackTelemetry.recordConsentChoice(context, enabled) }
            telemetryEnabled = StackTelemetry.isEnabled(context)
            telemetryStoredOptIn = StackTelemetry.hasStoredOptIn(context)
            statisticsOffer = false
        }
    }
}

@Composable
fun StartScreen(
    accountLabel: String = "Conta não conectada",
    accountBusy: Boolean = false,
    accountError: String? = null,
    accountCollision: Boolean = false,
    referralUid: String? = null,
    guestAccount: Boolean = false,
    onGoogleAuth: () -> Unit = {},
    onConnectAccount: () -> Unit = {},
    onAccountSignOut: () -> Unit = {},
    onEnterExistingGoogle: () -> Unit = {},
    onDismissCollision: () -> Unit = {},
    mission: DailyMission,
    streak: Int,
    onStartGame: () -> Unit,
    onOpenAvatar: () -> Unit = {},
    telemetryEnabled: Boolean = false,
    onTelemetryToggle: () -> Unit = {},
    checkInState: CheckInState? = null,
    lumisState: LumisSnapshot? = null,
    playGamesAvailable: Boolean = false,
    playGamesConnected: Boolean = false,
    showLeaderboard: Boolean = false,
    showAchievements: Boolean = false,
    onPlayGamesSignIn: () -> Unit = {},
    onShowLeaderboard: () -> Unit = {},
    onShowAchievements: () -> Unit = {},
    showBanner: Boolean = false,
    showPrivacyOptions: Boolean = false,
    onPrivacyOptions: () -> Unit = {},
    onReviewAge: (() -> Unit)? = null,
    musicEnabled: Boolean = true,
    effectsEnabled: Boolean = true,
    onMusicToggle: () -> Unit = {},
    onEffectsToggle: () -> Unit = {},
    coreView: CoreView = CoreView(CoreStatus.VISITOR),
    onCoreRefresh: () -> Unit = {},
    telemetryCollectionApproved: Boolean = false,
    telemetryStoredOptIn: Boolean = false,
    referralAllowed: Boolean = false
) {
    val primaryColor = Color(0xFF1A6786)
    val context = LocalContext.current

    val bannerHeight = if (showBanner) bannerHeightDp(context, with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp().value.toInt() }.coerceAtLeast(1)) else 0
    // A conta fica no canto superior direito, sem ocupar o centro do menu.
    var accountMenuOpen by remember { mutableStateOf(false) }
    var statsInfoOpen by remember { mutableStateOf(false) }
    var referralOpen by remember(referralAllowed) { mutableStateOf(false) }
    var signOutConfirmOpen by remember { mutableStateOf(false) }
    val accountMenuWidth = (with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp().value.toInt() }.coerceAtLeast(1) - 32).coerceIn(220, 320).dp
    BackHandler(enabled = accountMenuOpen) {
        if (statsInfoOpen) statsInfoOpen = false else accountMenuOpen = false
    }


    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(R.drawable.stack_factory_background),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.48f))
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                // Reserva espaço para o acesso ao perfil inclusive em telas compactas.
                .padding(horizontal = 24.dp)
                .padding(top = 86.dp, bottom = if (showBanner) (bannerHeight + 24).dp else 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "STACK",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 6.sp
            )
            Text(
                text = "FACTORY",
                color = primaryColor,
                fontSize = 42.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Calcule o encaixe. Escolha suas habilidades. Supere seu recorde.",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))

            Box(
                modifier = Modifier
                    .size(width = 220.dp, height = 58.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(primaryColor)
                    .border(
                        1.dp,
                        Color.White.copy(alpha = 0.20f),
                        RoundedCornerShape(18.dp)
                    )
                    .clickable(onClick = onStartGame),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "JOGAR",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Desafio de precisão e tempo de reação",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 12.sp
            )
            StackTechniqueButton()
            Spacer(Modifier.height(20.dp))

            DailyMissionCard(mission = mission, streak = streak)
            if (lumisState != null) {
                Spacer(Modifier.height(14.dp))
                LumisWalletCard(lumisState, accountScoped = referralUid != null)
                Spacer(Modifier.height(12.dp))
                androidx.compose.material3.OutlinedButton(
                    onClick = onOpenAvatar,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("MEU AVATAR", color = Color.White, fontWeight = FontWeight.Bold) }
            }
            if (checkInState != null) {
                Spacer(Modifier.height(14.dp))
                CheckInDashboard(checkInState)
            }
            if (playGamesAvailable) {
                Spacer(Modifier.height(14.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0F172A).copy(alpha = 0.80f))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("GOOGLE PLAY GAMES", fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.height(8.dp))
                    if (!playGamesConnected) {
                        Text(
                            "Sem conexão. Você pode jogar normalmente.",
                            color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp
                        )
                        PlayGamesMenuAction("Conectar ao Play Games", onPlayGamesSignIn)
                    } else {
                        if (showLeaderboard) PlayGamesMenuAction("Ranking global", onShowLeaderboard)
                        if (showAchievements) PlayGamesMenuAction("Conquistas", onShowAchievements)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            if (DebugIntegrationMode.ads(context) || DebugIntegrationMode.telemetry(context)) {
                Text("AMBIENTE DE TESTE • " +
                    (if (DebugIntegrationMode.ads(context)) "Anúncios demo " else "") +
                    (if (DebugIntegrationMode.telemetry(context)) "Eventos locais" else ""),
                    color = Color.White, fontSize = 12.sp)
            }
            if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
                (DebugIntegrationMode.ads(context) || DebugIntegrationMode.telemetry(context))) {
                androidx.compose.material3.OutlinedButton(onClick = {
                    context.startActivity(android.content.Intent().setClassName(context,
                        "com.diegoluan.stackfactory.integration.PurchaseLabActivity"))
                }) { Text("Laboratório de compras (sem dinheiro)") }
            }
            if (onReviewAge != null) {
                TextButton(onClick = onReviewAge) { Text("Informação de idade", color = Color(0xFFB7EDFF)) }
            }
            if (showPrivacyOptions) {
                Text(
                    text = "OPÇÕES DE PRIVACIDADE",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clickable(onClick = onPrivacyOptions)
                        .padding(10.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        AppVersionLabel(
            modifier = Modifier.align(Alignment.TopStart).statusBarsPadding()
                .padding(start = 16.dp, top = 10.dp)
        )
        // Ao abrir o perfil, tocar fora fecha o painel sem acionar o menu atrás.
        if (accountMenuOpen) {
            Box(
                modifier = Modifier.fillMaxSize().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { accountMenuOpen = false }
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 10.dp, end = 16.dp),
            horizontalAlignment = Alignment.End
        ) {
            Box(
                modifier = Modifier.size(52.dp)
                    .clip(CircleShape)
                    .background(Color(0xE512203B))
                    .border(1.dp, Color(0xFF58E7FF).copy(alpha = 0.65f), CircleShape)
                    .clickable { accountMenuOpen = !accountMenuOpen }
                    .padding(5.dp)
                    .semantics {
                        role = Role.Button
                        contentDescription = if (accountMenuOpen) "Fechar menu da conta" else "Abrir menu da conta"
                    },
                contentAlignment = Alignment.Center
            ) {
                // A imagem usa o ícone real do app, incluindo ícones adaptativos Android.
                AndroidView(
                    factory = { viewContext ->
                        ImageView(viewContext).apply {
                            setImageDrawable(viewContext.packageManager.getApplicationIcon(
                                viewContext.applicationInfo
                            ))
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            isClickable = false
                            isFocusable = false
                        }
                    },
                    modifier = Modifier.size(42.dp)
                )
                // Indica o tipo de acesso; não representa estado da rede.
                Box(
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(
                            if (accountLabel.startsWith("Modo offline")) Color(0xFFFFB84D)
                            else Color(0xFF4ADE80)
                        )
                        .border(2.dp, Color(0xFF101A30), CircleShape)
                )
            }

            if (accountMenuOpen) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier.width(accountMenuWidth)
                        .heightIn(max = (with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp().value.toInt() }.coerceAtLeast(1) - 120).coerceAtLeast(190).dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xF7111D34))
                        .verticalScroll(rememberScrollState())
                        .border(
                            1.dp, Color(0xFF58E7FF).copy(alpha = 0.42f),
                            RoundedCornerShape(20.dp)
                        )
                        .padding(12.dp),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text("MINHA CONTA", color = Color(0xFF75E9FF), fontSize = 11.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Text(accountLabel, color = Color.White, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
                    CoreProfileCard(coreView, onCoreRefresh)
                    LumisStoreCard(onCoreRefresh)
                    Spacer(Modifier.height(8.dp))
                    if (referralUid != null) {
                        if (referralAllowed) {
                            ProfileMenuAction(
                                "Indicar amigo",
                                onClick = {
                                    accountMenuOpen = false
                                    referralOpen = true
                                },
                                prominent = true
                            )
                        }
                        ProfileMenuAction("Sair da conta", onClick = {
                            accountMenuOpen = false
                            signOutConfirmOpen = true
                        })
                    } else {
                        ProfileMenuAction("Iniciar sessão", onClick = {
                            accountMenuOpen = false
                            onConnectAccount()
                        }, prominent = true)
                    }
                    PrivacyCenterButton(accountUid = referralUid?.takeUnless { guestAccount })
                    Spacer(Modifier.height(12.dp))
                    Box(
                        Modifier.fillMaxWidth().height(1.dp)
                            .background(Color.White.copy(alpha = 0.14f))
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "PREFERÊNCIAS",
                        color = Color(0xFF87ABC6),
                        fontSize = 11.sp,
                        letterSpacing = 1.2.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                    )
                    MenuPreferenceToggle(
                        symbol = "♫",
                        title = "Música",
                        enabled = musicEnabled,
                        onToggle = { if (it != musicEnabled) onMusicToggle() }
                    )
                    MenuPreferenceToggle(
                        symbol = "♪",
                        title = "Efeitos",
                        enabled = effectsEnabled,
                        onToggle = { if (it != effectsEnabled) onEffectsToggle() }
                    )
                    if (telemetryCollectionApproved) {
                        MenuPreferenceToggle(
                            symbol = "▤",
                            title = "Estatísticas",
                            enabled = telemetryEnabled,
                            onToggle = { if (it != telemetryEnabled) onTelemetryToggle() },
                            info = {
                                Box {
                                    Box(
                                        modifier = Modifier.size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF293D5A))
                                            .border(1.dp, Color(0xFF5EC8E9).copy(alpha = 0.55f), CircleShape)
                                            .clickable { statsInfoOpen = !statsInfoOpen }
                                            .semantics {
                                                role = Role.Button
                                                contentDescription = "Sobre as estatísticas e privacidade"
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("?", color = Color(0xFFB7EDFF), fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold)
                                    }
                                    DropdownMenu(
                                        expanded = statsInfoOpen,
                                        onDismissRequest = { statsInfoOpen = false },
                                        modifier = Modifier.width(accountMenuWidth)
                                            .background(Color(0xFF14243F))
                                    ) {
                                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                                            Text("Sobre as estatísticas", color = Color.White,
                                                fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                            Spacer(Modifier.height(7.dp))
                                            Text(
                                                "Quando ativadas, enviam eventos de uso e partidas ao Google Analytics e relatórios de falhas ao Crashlytics para melhorar o jogo. " +
                                                    "Não usamos essa opção para personalizar anúncios. " +
                                                    "Você pode desativar a coleta a qualquer momento. " +
                                                    "O backup do progresso é independente desta opção.",
                                                color = Color.White.copy(alpha = 0.83f),
                                                fontSize = 12.sp,
                                                lineHeight = 18.sp
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                "Entendi",
                                                color = Color(0xFF76E5FF),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp,
                                                modifier = Modifier.align(Alignment.End)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { statsInfoOpen = false }
                                                    .padding(9.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    } else {
                        Text("Estatísticas opcionais indisponíveis para este perfil. O progresso do jogo é independente.",
                            color = Color(0xFFBAC8DB), fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 8.dp))
                        if (telemetryStoredOptIn) {
                            TextButton(onClick = onTelemetryToggle) {
                                Text("Revogar preferência anterior", color = Color(0xFFB7EDFF))
                            }
                        }
                    }
                }
            }
        }

        if (signOutConfirmOpen) {
            com.diegoluan.stackfactory.auth.AccountSignOutDialog(
                guest = guestAccount,
                onConfirm = { signOutConfirmOpen = false; onAccountSignOut() },
                onDismiss = { signOutConfirmOpen = false }
            )
        }

        if (referralOpen && referralAllowed && referralUid != null) {
            com.diegoluan.stackfactory.referral.ReferralDialog(
                uid = referralUid,
                isGuest = guestAccount,
                busy = accountBusy,
                error = accountError,
                accountCollision = accountCollision,
                onGoogleLink = onGoogleAuth,
                onUseExistingGoogle = onEnterExistingGoogle,
                onKeepGuest = onDismissCollision,
                onDismiss = { referralOpen = false }
            )
        }

        if (showBanner) {
            Box(
                modifier = Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth().height(bannerHeight.dp)
                    .background(Color(0xFF101827)),
                contentAlignment = Alignment.BottomCenter
            ) {
                BannerAd(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun DailyMissionCard(mission: DailyMission, streak: Int) {
    val progress = (
        mission.progress.toFloat() / mission.target.coerceAtLeast(1)
    ).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF0F172A).copy(alpha = 0.82f))
            .border(
                1.dp,
                Color.White.copy(alpha = 0.18f),
                RoundedCornerShape(18.dp)
            )
            .padding(18.dp)
    ) {
        Text(
            text = "🎯 MISSÃO DO DIA",
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = mission.title,
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 15.sp
        )
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(6.dp)),
            color = Color(0xFF60A5FA),
            trackColor = Color.White.copy(alpha = 0.18f)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (mission.completed) {
                "✅ Missão concluída!"
            } else {
                "${mission.progress}/${mission.target} concluídos"
            },
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 13.sp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "🔥 Sequência: $streak dia(s)",
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 12.sp
        )
    }
}

/** Configuração compacta: a preferência é salva pelos controladores existentes. */
@Composable
private fun MenuPreferenceToggle(
    symbol: String,
    title: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    info: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF243B56)),
            contentAlignment = Alignment.Center
        ) {
            Text(symbol, color = Color(0xFF8CE8FF), fontSize = 17.sp)
        }
        Text(
            text = title,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        if (info != null) info()
        Switch(
            checked = enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.semantics {
                contentDescription = "$title: ${if (enabled) "ligado" else "desligado"}"
            },
            colors = SwitchDefaults.colors(
                checkedTrackColor = Color(0xFF32C6D7),
                checkedThumbColor = Color(0xFF102E43),
                uncheckedTrackColor = Color(0xFF334B65),
                uncheckedThumbColor = Color(0xFFD9E1EE),
                uncheckedBorderColor = Color(0xFF66859A)
            )
        )
    }
}

@Composable
private fun ProfileMenuAction(
    title: String,
    onClick: () -> Unit,
    prominent: Boolean = false
) {
    Text(
        text = title,
        modifier = Modifier.fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (prominent) Color(0xFF2459B2) else Color(0xFF213651))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        color = Color.White,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun PlayGamesMenuAction(title: String, onClick: () -> Unit) {
    Text(
        text = title,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF223C65))
            .clickable(onClick = onClick)
            .padding(12.dp),
        color = Color.White,
        fontSize = 14.sp,
        textAlign = TextAlign.Center,
        fontWeight = FontWeight.SemiBold
    )
}
