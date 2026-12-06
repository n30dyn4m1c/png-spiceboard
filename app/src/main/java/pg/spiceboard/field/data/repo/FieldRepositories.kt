package pg.spiceboard.field.data.repo

import kotlinx.coroutines.flow.Flow
import pg.spiceboard.field.data.dao.FarmerDao
import pg.spiceboard.field.data.dao.HarvestDao
import pg.spiceboard.field.data.dao.HarvestWithFarmer
import pg.spiceboard.field.data.dao.InspectionDao
import pg.spiceboard.field.data.dao.PlotDao
import pg.spiceboard.field.data.dao.PurchaseDao
import pg.spiceboard.field.data.dao.VisitDao
import pg.spiceboard.field.data.dao.VisitWithFarmer
import pg.spiceboard.field.data.model.Farmer
import pg.spiceboard.field.data.model.Harvest
import pg.spiceboard.field.data.model.InspectionLot
import pg.spiceboard.field.data.model.Plot
import pg.spiceboard.field.data.model.Purchase
import pg.spiceboard.field.data.model.Visit

/*
 * Repositories are the only layer that talks to Room. They are thin today, but they are the
 * seam where sync hooks in later (e.g. "save locally, then nudge the uploader") without
 * touching any screen.
 */

class FarmerRepository(private val farmers: FarmerDao, private val plots: PlotDao) {
    fun search(query: String): Flow<List<Farmer>> = farmers.search(query.trim(), limit = 200)
    fun observe(id: String): Flow<Farmer?> = farmers.observe(id)
    suspend fun get(id: String): Farmer? = farmers.get(id)
    suspend fun save(farmer: Farmer) = farmers.upsert(farmer)
    suspend fun possibleDuplicate(name: String, village: String, excludeId: String): Boolean =
        farmers.countSameNameInVillage(name.trim(), village.trim(), excludeId) > 0
    suspend fun knownLlgs(district: String) = farmers.knownLlgs(district)
    suspend fun knownVillages(llg: String) = farmers.knownVillages(llg)

    fun plotsFor(farmerId: String): Flow<List<Plot>> = plots.forFarmer(farmerId)
    suspend fun plotCount(farmerId: String) = plots.countForFarmer(farmerId)
    suspend fun savePlot(plot: Plot) = plots.upsert(plot)
}

class ActivityRepository(private val visits: VisitDao, private val harvests: HarvestDao) {
    suspend fun saveVisit(visit: Visit) = visits.upsert(visit)
    fun visitsFor(farmerId: String): Flow<List<Visit>> = visits.forFarmer(farmerId)
    fun recentVisits(limit: Int = 50): Flow<List<VisitWithFarmer>> = visits.recent(limit)

    suspend fun saveHarvest(harvest: Harvest) = harvests.upsert(harvest)
    fun recentHarvests(limit: Int = 50): Flow<List<HarvestWithFarmer>> = harvests.recent(limit)
}

class TradeRepository(private val purchases: PurchaseDao, private val inspections: InspectionDao) {
    suspend fun savePurchase(purchase: Purchase) = purchases.upsert(purchase)
    fun recentPurchases(limit: Int = 50): Flow<List<Purchase>> = purchases.recent(limit)
    suspend fun lastBuyerName(): String? = purchases.lastBuyerName()

    suspend fun saveInspection(lot: InspectionLot) = inspections.upsert(lot)
    fun recentInspections(limit: Int = 50): Flow<List<InspectionLot>> = inspections.recent(limit)
    suspend fun lotCodeTaken(code: String): Boolean = inspections.countWithCode(code) > 0
}
