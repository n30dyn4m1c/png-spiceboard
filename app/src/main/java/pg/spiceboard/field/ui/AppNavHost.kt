package pg.spiceboard.field.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import pg.spiceboard.field.data.model.User
import pg.spiceboard.field.ui.auth.OfficerSetupScreen
import pg.spiceboard.field.ui.enforcement.CaseFormScreen
import pg.spiceboard.field.ui.enforcement.LicenceCheckScreen
import pg.spiceboard.field.ui.enforcement.SiteAuditFormScreen
import pg.spiceboard.field.ui.farmer.FarmerDetailScreen
import pg.spiceboard.field.ui.farmer.FarmerFormScreen
import pg.spiceboard.field.ui.farmer.FarmerListScreen
import pg.spiceboard.field.ui.harvest.HarvestFormScreen
import pg.spiceboard.field.ui.home.HomeScreen
import pg.spiceboard.field.ui.inspection.InspectionFormScreen
import pg.spiceboard.field.ui.plot.PlotFormScreen
import pg.spiceboard.field.ui.purchase.PurchaseFormScreen
import pg.spiceboard.field.ui.records.RecordsScreen
import pg.spiceboard.field.ui.sync.ServerSetupScreen
import pg.spiceboard.field.ui.visit.VisitFormScreen

/** Route names. Optional farmerId lets any form open pre-linked to a farmer. */
object Routes {
    const val HOME = "home"
    const val FARMERS = "farmers"
    const val FARMER_DETAIL = "farmer/{farmerId}"
    const val FARMER_FORM = "farmer_form?farmerId={farmerId}"
    const val PLOT_FORM = "plot_form/{farmerId}"
    const val VISIT_FORM = "visit_form?farmerId={farmerId}"
    const val HARVEST_FORM = "harvest_form?farmerId={farmerId}"
    const val PURCHASE_FORM = "purchase_form?farmerId={farmerId}"
    const val INSPECTION_FORM = "inspection_form?farmerId={farmerId}"
    const val RECORDS = "records"
    const val ADD_OFFICER = "add_officer"
    const val SERVER_SETUP = "server_setup"
    const val LICENCE_CHECK = "licence_check"
    const val SITE_AUDIT = "site_audit"
    const val CASE_FORM = "case_form"

    fun farmerDetail(id: String) = "farmer/$id"
    fun farmerForm(id: String? = null) = if (id == null) "farmer_form" else "farmer_form?farmerId=$id"
    fun plotForm(farmerId: String) = "plot_form/$farmerId"
    fun visitForm(farmerId: String? = null) = withFarmer("visit_form", farmerId)
    fun harvestForm(farmerId: String? = null) = withFarmer("harvest_form", farmerId)
    fun purchaseForm(farmerId: String? = null) = withFarmer("purchase_form", farmerId)
    fun inspectionForm(farmerId: String? = null) = withFarmer("inspection_form", farmerId)
    private fun withFarmer(base: String, farmerId: String?) = if (farmerId == null) base else "$base?farmerId=$farmerId"
}

private val optionalFarmerArg = listOf(navArgument("farmerId") { type = NavType.StringType; nullable = true; defaultValue = null })
private val requiredFarmerArg = listOf(navArgument("farmerId") { type = NavType.StringType })

@Composable
fun AppNavHost(user: User, nav: NavHostController = rememberNavController()) {
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) { HomeScreen(user = user, navigate = { nav.navigate(it) }) }
        composable(Routes.FARMERS) {
            FarmerListScreen(
                onBack = back,
                onOpen = { nav.navigate(Routes.farmerDetail(it)) },
                onRegister = { nav.navigate(Routes.farmerForm()) },
            )
        }
        composable(Routes.FARMER_DETAIL, requiredFarmerArg) { entry ->
            val id = entry.arguments?.getString("farmerId").orEmpty()
            FarmerDetailScreen(onBack = back, navigate = { nav.navigate(it) }, farmerId = id)
        }
        composable(Routes.FARMER_FORM, optionalFarmerArg) { entry ->
            val editing = entry.arguments?.getString("farmerId") != null
            FarmerFormScreen(
                onBack = back,
                onSaved = { id ->
                    if (editing) {
                        nav.popBackStack()
                    } else {
                        // After registering, go straight to the farmer so "add plot" is one tap away.
                        nav.navigate(Routes.farmerDetail(id)) { popUpTo(Routes.FARMER_FORM) { inclusive = true } }
                    }
                },
            )
        }
        composable(Routes.PLOT_FORM, requiredFarmerArg) { PlotFormScreen(onBack = back, onSaved = back) }
        composable(Routes.VISIT_FORM, optionalFarmerArg) { VisitFormScreen(onBack = back, onSaved = back) }
        composable(Routes.HARVEST_FORM, optionalFarmerArg) { HarvestFormScreen(onBack = back, onSaved = back) }
        composable(Routes.PURCHASE_FORM, optionalFarmerArg) { PurchaseFormScreen(onBack = back, onSaved = back) }
        composable(Routes.INSPECTION_FORM, optionalFarmerArg) { InspectionFormScreen(onBack = back, onSaved = back) }
        composable(Routes.RECORDS) { RecordsScreen(onBack = back, onOpenFarmer = { nav.navigate(Routes.farmerDetail(it)) }) }
        composable(Routes.ADD_OFFICER) { OfficerSetupScreen(firstRun = false, onDone = back, onBack = back) }
        composable(Routes.SERVER_SETUP) { ServerSetupScreen(onBack = back) }
        composable(Routes.LICENCE_CHECK) { LicenceCheckScreen(onBack = back) }
        composable(Routes.SITE_AUDIT) { SiteAuditFormScreen(onBack = back, onSaved = back) }
        composable(Routes.CASE_FORM) { CaseFormScreen(onBack = back, onSaved = back) }
    }
}
