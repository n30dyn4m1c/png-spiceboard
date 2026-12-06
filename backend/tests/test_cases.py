from .conftest import case, login_as
from .test_register import _business, _licence


def test_case_upload_review_and_map(admin, device):
    device_id, headers = device
    bid = _business(admin)
    _licence(admin, bid, licence_no="SB-123")
    reports = [case(device_id), case(device_id, case_type="TAMPERED_PRODUCT", licence_no="sb-123 ",
                                     business_name="Sepik Spice", latitude=None, longitude=None)]
    r = admin.post("/api/v1/sync/push", json={"compliance_cases": reports}, headers=headers)
    assert len(r.json()["accepted"]) == 2 and r.json()["conflicts"] == []

    cases = admin.get("/api/cases").json()
    assert {c["status"] for c in cases} == {"OPEN"}
    tampered = next(c for c in cases if c["case_type"] == "TAMPERED_PRODUCT")
    assert tampered["registered_business"] == "Sepik Spice Ltd"
    assert admin.get("/api/dashboard/summary").json()["register"]["open_cases"] == 2

    fc = admin.get("/api/cases/map").json()
    assert len(fc["features"]) == 1 and fc["features"][0]["geometry"]["type"] == "Point"

    cid = reports[0]["id"]
    r = admin.put(f"/api/cases/{cid}/review", json={"status": "INVESTIGATING", "assigned_to": "Maprik office",
                                                    "note": "Visit on Monday"})
    assert r.status_code == 200
    # The phone re-sending its report (a newer version) leaves the Board's follow-up alone.
    again = {**reports[0], "version": 2, "updated_at": reports[0]["updated_at"] + 5, "action_taken": "Warned"}
    admin.post("/api/v1/sync/push", json={"compliance_cases": [again]}, headers=headers)
    row = next(c for c in admin.get("/api/cases").json() if c["id"] == cid)
    assert (row["status"], row["assigned_to"], row["action_taken"]) == ("INVESTIGATING", "Maprik office", "Warned")

    admin.put(f"/api/cases/{cid}/review", json={"status": "CLOSED"})
    assert [c["id"] for c in admin.get("/api/cases", params={"open_only": True}).json()] == [reports[1]["id"]]
    assert admin.put("/api/cases/nope/review", json={"status": "CLOSED"}).status_code == 404
    csv = admin.get("/api/export/cases.csv")
    assert csv.status_code == 200 and "TAMPERED_PRODUCT" in csv.text

    admin.post("/api/admin/staff", json={"email": "v@b.test", "display_name": "V", "password": "long-enough-pw",
                                         "role": "VIEWER"})
    login_as(admin, "v@b.test", "long-enough-pw")
    assert admin.get("/api/cases").status_code == 200
    assert admin.put(f"/api/cases/{cid}/review", json={"status": "OPEN"}).status_code == 403


def test_case_needs_description(admin, device):
    device_id, headers = device
    r = admin.post("/api/v1/sync/push", json={"compliance_cases": [case(device_id, description="")]}, headers=headers)
    assert r.json()["conflicts"][0]["kind"] == "INVALID"
