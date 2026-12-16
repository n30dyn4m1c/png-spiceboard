"""Wire format for phone uploads.

Field names match the phone's Room column names (snake_case). Times are epoch milliseconds,
UTC, exactly as the phone stores them. Unknown fields are ignored so that a newer app version
can add fields without breaking an older server.

Enum values must match pg.spiceboard.field.domain.Enums on the phone. Extension topic codes are
plain strings on purpose (see ExtensionTopic on the phone).
"""

from datetime import datetime, timezone
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator

# Commodity codes are configurable (the `commodities` table, see migration 003), so the wire format
# only checks their shape. Staff endpoints check codes against the table (reference.py); phone
# uploads keep any well-formed code so a record is never lost because the list changed.
Commodity = Annotated[str, Field(pattern=r"^[A-Z][A-Z0-9_]{1,31}$")]
Gender = Literal["FEMALE", "MALE", "NOT_STATED"]
AgeBand = Literal["AGE_15_24", "AGE_25_34", "AGE_35_44", "AGE_45_54", "AGE_55_64", "AGE_65_PLUS"]
UserRole = Literal["EXTENSION_OFFICER", "QUALITY_INSPECTOR", "SUPERVISOR"]
VisitType = Literal["FARM_VISIT", "GROUP_TRAINING"]
ProductForm = Literal["GREEN", "CURED", "DRIED", "OTHER"]
SellerType = Literal["FARMER", "GROUP", "OTHER"]
AreaSource = Literal["ESTIMATED", "GPS_BOUNDARY"]
QualityGrade = Literal["A", "B", "C", "D", "REJECT"]
CaseType = Literal["UNLICENSED_TRADING", "EXPIRED_LICENCE", "TAMPERED_PRODUCT", "IMMATURE_HARVEST",
                   "BORDER_TRADE", "UNDERPAYMENT", "AUDIT_NON_COMPLIANCE", "UNPAID_LEVY", "OTHER"]
AuditStage = Literal["PRODUCTION_DRYING", "HANDLING_GRADING", "PACKING", "STORAGE", "TRANSPORT"]
AuditOutcome = Literal["COMPLIANT", "MINOR_ISSUES", "NON_COMPLIANT"]
BeanColour = Literal["DARK_BROWN_BLACK", "BROWN", "REDDISH_BROWN", "LIGHT_OR_PATCHY", "GREEN_UNCURED"]

Id = Annotated[str, Field(min_length=1, max_length=64)]
ShortText = Annotated[str, Field(max_length=200)]
LongText = Annotated[str, Field(max_length=4000)]
Lat = Annotated[float, Field(ge=-90, le=90)]
Lng = Annotated[float, Field(ge=-180, le=180)]
# 2000-01-01 .. 2100-01-01 in ms: catches seconds-vs-milliseconds mistakes.
EpochMs = Annotated[int, Field(ge=946_684_800_000, le=4_102_444_800_000)]


def ms_to_dt(ms: int | None) -> datetime | None:
    return None if ms is None else datetime.fromtimestamp(ms / 1000, tz=timezone.utc)


def dt_to_ms(dt: datetime | None) -> int | None:
    return None if dt is None else int(dt.timestamp() * 1000)


class _Record(BaseModel):
    """Audit and sync fields every record carries (RecordMeta on the phone)."""

    model_config = ConfigDict(extra="ignore")

    id: Id
    created_by: Id
    device_id: Id
    created_at: EpochMs
    updated_at: EpochMs
    updated_by: Id
    version: Annotated[int, Field(ge=1)]
    deleted: bool = False

    # Columns whose values are epoch ms on the wire and timestamptz in Postgres.
    _time_fields: tuple[str, ...] = ("created_at", "updated_at")

    def to_row(self) -> dict:
        row = self.model_dump()
        for name in self._time_fields:
            row[name] = ms_to_dt(row[name])
        return row


class _Located(_Record):
    latitude: Lat | None = None
    longitude: Lng | None = None
    gps_accuracy_m: Annotated[float, Field(ge=0)] | None = None


class FarmerIn(_Record):
    full_name: Annotated[str, Field(min_length=1, max_length=200)]
    gender: Gender
    birth_year: Annotated[int, Field(ge=1900, le=2100)] | None = None
    age_band: AgeBand | None = None
    phone: ShortText | None = None
    province: ShortText
    district: ShortText
    llg: ShortText
    village: ShortText
    group_name: ShortText | None = None
    photo: ShortText | None = None
    consent_given: bool
    consent_at: EpochMs | None = None
    notes: LongText | None = None

    _time_fields = ("created_at", "updated_at", "consent_at")

    @field_validator("consent_given")
    @classmethod
    def _consent_required(cls, v: bool) -> bool:
        # The app refuses to save a farmer without consent; the server holds the same line.
        if not v:
            raise ValueError("farmer record without consent")
        return v


class GeoPointIn(BaseModel):
    lat: Lat
    lng: Lng


class PlotIn(_Located):
    farmer_id: Id
    name: Annotated[str, Field(min_length=1, max_length=200)]
    commodity: Commodity
    variety: ShortText | None = None
    area_ha: Annotated[float, Field(ge=0, le=10_000)] | None = None
    area_source: AreaSource | None = None
    vine_count: Annotated[int, Field(ge=0)] | None = None
    planting_year: Annotated[int, Field(ge=1900, le=2100)] | None = None
    boundary: Annotated[list[GeoPointIn], Field(max_length=500)] = []
    notes: LongText | None = None

    def to_row(self) -> dict:
        row = super().to_row()
        row["boundary"] = [p.model_dump() for p in self.boundary]
        return row

    def boundary_wkt(self) -> str | None:
        """Closed polygon ring, or None when fewer than 3 distinct corners were walked."""
        pts = [(p.lng, p.lat) for p in self.boundary]
        if len(set(pts)) < 3:
            return None
        if pts[0] != pts[-1]:
            pts.append(pts[0])
        return "POLYGON((" + ", ".join(f"{x} {y}" for x, y in pts) + "))"


class VisitIn(_Located):
    farmer_id: Id | None = None
    plot_id: Id | None = None
    visit_type: VisitType
    visit_date: EpochMs
    topics: Annotated[list[Annotated[str, Field(max_length=64)]], Field(max_length=50)] = []
    advice: LongText | None = None
    pests_observed: LongText | None = None
    group_name: ShortText | None = None
    attendees_total: Annotated[int, Field(ge=0)] | None = None
    attendees_female: Annotated[int, Field(ge=0)] | None = None
    photos: Annotated[list[ShortText], Field(max_length=50)] = []
    notes: LongText | None = None

    _time_fields = ("created_at", "updated_at", "visit_date")


class HarvestIn(_Record):
    farmer_id: Id
    plot_id: Id | None = None
    harvest_date: EpochMs
    commodity: Commodity
    form: ProductForm
    quantity_kg: Annotated[float, Field(gt=0, le=1_000_000)]
    notes: LongText | None = None

    _time_fields = ("created_at", "updated_at", "harvest_date")


class PurchaseIn(_Located):
    seller_type: SellerType
    farmer_id: Id | None = None
    seller_name: Annotated[str, Field(min_length=1, max_length=200)]
    buyer_name: Annotated[str, Field(min_length=1, max_length=200)]
    buyer_licence_no: ShortText | None = None
    purchase_date: EpochMs
    commodity: Commodity
    form: ProductForm
    grade: QualityGrade | None = None
    quantity_kg: Annotated[float, Field(gt=0, le=1_000_000)]
    price_per_kg_toea: Annotated[int, Field(ge=0)]
    total_toea: Annotated[int, Field(ge=0)]
    location_name: ShortText | None = None
    receipt_photo: ShortText | None = None
    notes: LongText | None = None

    _time_fields = ("created_at", "updated_at", "purchase_date")


class InspectionIn(_Located):
    lot_code: Annotated[str, Field(min_length=1, max_length=64)]
    farmer_id: Id | None = None
    purchase_id: Id | None = None
    seller_name: ShortText | None = None
    inspection_date: EpochMs
    commodity: Commodity
    form: ProductForm
    weight_kg: Annotated[float, Field(ge=0)] | None = None
    bean_length_cm: Annotated[float, Field(ge=0, le=100)] | None = None
    colour: BeanColour | None = None
    moisture_pct: Annotated[float, Field(ge=0, le=100)] | None = None
    split_pct: Annotated[float, Field(ge=0, le=100)] | None = None
    # Generic (non-vanilla) grading measurements; schema 3. Older phones leave them out.
    foreign_matter_pct: Annotated[float, Field(ge=0, le=100)] | None = None
    defects_pct: Annotated[float, Field(ge=0, le=100)] | None = None
    mould_present: bool
    suggested_grade: QualityGrade | None = None
    grade: QualityGrade
    photos: Annotated[list[ShortText], Field(max_length=50)] = []
    notes: LongText | None = None

    _time_fields = ("created_at", "updated_at", "inspection_date")


class ComplianceCaseIn(_Located):
    """An officer's report of a possible breach (plan module 8). The Board's follow-up is kept
    separately in case_reviews, so re-uploading the report never overwrites it."""

    case_date: EpochMs
    case_type: CaseType
    business_name: ShortText | None = None
    licence_no: ShortText | None = None
    people_involved: LongText | None = None
    commodity: Commodity | None = None
    quantity_kg: Annotated[float, Field(ge=0, le=1_000_000)] | None = None
    description: Annotated[str, Field(min_length=1, max_length=4000)]
    action_taken: LongText | None = None
    photos: Annotated[list[ShortText], Field(max_length=50)] = []
    location_name: ShortText | None = None

    _time_fields = ("created_at", "updated_at", "case_date")


class SiteAuditIn(_Located):
    """A Spice Inspector's audit of a site or process stage (schema 4). Failed checks are plain
    codes, like extension topics, so codes added later never break an older server."""

    audit_date: EpochMs
    business_name: Annotated[str, Field(min_length=1, max_length=200)]
    licence_no: ShortText | None = None
    stage: AuditStage
    commodity: Commodity | None = None
    failed_checks: Annotated[list[Annotated[str, Field(max_length=64)]], Field(max_length=50)] = []
    outcome: AuditOutcome
    findings: LongText | None = None
    corrective_action: LongText | None = None
    follow_up_date: EpochMs | None = None
    lot_codes: Annotated[list[Annotated[str, Field(max_length=64)]], Field(max_length=200)] = []
    case_id: Id | None = None
    photos: Annotated[list[ShortText], Field(max_length=50)] = []
    location_name: ShortText | None = None

    _time_fields = ("created_at", "updated_at", "audit_date", "follow_up_date")


class OfficerIn(BaseModel):
    model_config = ConfigDict(extra="ignore")

    id: Id
    display_name: Annotated[str, Field(min_length=1, max_length=200)]
    role: UserRole
    active: bool = True


# Wire key -> (database table, model). Order matters: parents before children, so that a
# dashboard reading mid-upload never sees a plot whose farmer has not arrived yet.
RECORD_TYPES: dict[str, tuple[str, type[_Record]]] = {
    "farmers": ("farmers", FarmerIn),
    "plots": ("plots", PlotIn),
    "visits": ("visits", VisitIn),
    "harvests": ("harvests", HarvestIn),
    "purchases": ("purchases", PurchaseIn),
    "inspections": ("inspection_lots", InspectionIn),
    "compliance_cases": ("compliance_cases", ComplianceCaseIn),
    "site_audits": ("site_audits", SiteAuditIn),
}

MAX_RECORDS_PER_PUSH = 2000


class PushIn(BaseModel):
    """Lists stay as raw dicts here; each record is validated on its own so one bad record
    cannot block the rest of the batch."""

    model_config = ConfigDict(extra="ignore")

    schema_version: int = 1
    officers: list[dict] = []
    farmers: list[dict] = []
    plots: list[dict] = []
    visits: list[dict] = []
    harvests: list[dict] = []
    purchases: list[dict] = []
    inspections: list[dict] = []
    compliance_cases: list[dict] = []
    site_audits: list[dict] = []


class EnrollIn(BaseModel):
    code: Annotated[str, Field(min_length=4, max_length=32)]
    device_id: Id
    label: Annotated[str, Field(max_length=200)] = ""
