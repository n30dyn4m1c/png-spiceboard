from .conftest import enroll_device, farmer, plot


def _setup(admin):
    a_id, a = enroll_device(admin, "phone-a")
    b_id, b = enroll_device(admin, "phone-b")
    wewak = farmer(a_id)
    aitape = farmer(a_id, full_name="Peter Wani", province="West Sepik", district="Aitape", village="Malol")
    p = plot(a_id, wewak["id"])
    r = admin.post("/api/v1/sync/push", json={"farmers": [wewak, aitape], "plots": [p]}, headers=a)
    assert r.json()["conflicts"] == []
    return (a_id, a), (b_id, b), wewak, aitape, p


def _pull(client, headers, **params):
    r = client.get("/api/v1/sync/pull", params=params, headers=headers)
    assert r.status_code == 200, r.text
    return r.json()


def test_phone_without_areas_gets_no_farmers(admin):
    _, (_, b), *_ = _setup(admin)
    out = _pull(admin, b)
    assert out["farmers"] == [] and out["plots"] == [] and out["more"] is False
    assert out["register"]["licences"] == []


def test_pull_by_area_with_cursor(admin):
    (a_id, a), (b_id, b), wewak, aitape, p = _setup(admin)
    r = admin.put(f"/api/admin/devices/{b_id}/areas", json={"areas": [{"province": "East Sepik"}]})
    assert r.status_code == 200 and r.json()["areas_rev"] == 1

    first = _pull(admin, b)
    assert [f["id"] for f in first["farmers"]] == [wewak["id"]]
    assert [x["id"] for x in first["plots"]] == [p["id"]]
    got = first["farmers"][0]
    # Same wire format the phone uploads: epoch ms, enum names.
    assert got["created_at"] == wewak["created_at"] and got["consent_at"] == wewak["consent_at"]
    assert got["version"] == 1 and got["gender"] == "FEMALE"
    assert first["plots"][0]["boundary"] == p["boundary"]

    again = _pull(admin, b, cursor=first["cursor"], register_etag=first["register"]["etag"])
    assert again["farmers"] == [] and again["plots"] == [] and again["register"] is None

    # An edit on phone A reaches phone B on its next pull.
    edited = {**wewak, "village": "Mushu", "version": 2, "updated_at": wewak["updated_at"] + 1000}
    admin.post("/api/v1/sync/push", json={"farmers": [edited]}, headers=a)
    nxt = _pull(admin, b, cursor=again["cursor"])
    assert [(f["village"], f["version"]) for f in nxt["farmers"]] == [("Mushu", 2)]
    assert nxt["plots"] == []

    # Phone A never gets its own records back.
    admin.put(f"/api/admin/devices/{a_id}/areas", json={"areas": [{"province": "East Sepik"}]})
    assert _pull(admin, a)["farmers"] == []


def test_paging_and_area_change_restart(admin):
    (a_id, a), (b_id, b), *_ = _setup(admin)
    admin.put(f"/api/admin/devices/{b_id}/areas",
              json={"areas": [{"province": "East Sepik"}, {"province": "West Sepik", "district": "Aitape"}]})
    page1 = _pull(admin, b, limit=1)
    assert len(page1["farmers"]) == 1 and page1["more"] is True
    page2 = _pull(admin, b, limit=1, cursor=page1["cursor"])
    assert len(page2["farmers"]) == 1 and page2["farmers"][0]["id"] != page1["farmers"][0]["id"]
    page3 = _pull(admin, b, limit=1, cursor=page2["cursor"])
    assert page3["farmers"] == []

    # Narrowing to a district elsewhere: the old cursor is stale, the phone starts again.
    admin.put(f"/api/admin/devices/{b_id}/areas", json={"areas": [{"province": "West Sepik", "district": "Nuku"}]})
    assert _pull(admin, b, cursor=page3["cursor"])["farmers"] == []
    admin.put(f"/api/admin/devices/{b_id}/areas", json={"areas": [{"province": "West Sepik", "district": "Aitape"}]})
    restarted = _pull(admin, b, cursor=page3["cursor"])
    assert [f["district"] for f in restarted["farmers"]] == ["Aitape"]
    assert _pull(admin, b, cursor="not-a-cursor")["farmers"]  # garbage cursor = start again


def test_register_is_sent_when_it_changes(admin):
    _, (_, b), *_ = _setup(admin)
    before = _pull(admin, b)["register"]["etag"]
    bid = admin.post("/api/register/businesses", json={"name": "Sepik Spice Ltd", "kinds": ["BUYER"]}).json()["id"]
    admin.post("/api/register/licences", json={
        "business_id": bid, "licence_type": "BUYER", "status": "ACTIVE", "licence_no": "SB-123",
        "issued_on": "2026-01-01", "expires_on": "2099-12-31"})
    out = _pull(admin, b, register_etag=before)
    lic = out["register"]["licences"]
    assert [(x["licence_no"], x["business_name"], x["expires_on"]) for x in lic] == [("SB-123", "Sepik Spice Ltd", "2099-12-31")]


def test_pull_needs_device_token(client):
    assert client.get("/api/v1/sync/pull").status_code == 401


def test_slow_upload_is_not_skipped(admin):
    """A row written by a transaction that commits late must still reach the phone, even though
    rows from later transactions committed first."""
    import psycopg

    from .conftest import DB_URL

    (a_id, a), (b_id, b), *_ = _setup(admin)
    admin.put(f"/api/admin/devices/{b_id}/areas", json={"areas": [{"province": "East Sepik"}]})
    cursor = _pull(admin, b)["cursor"]

    slow = psycopg.connect(DB_URL)  # an upload still running
    slow.execute(
        "INSERT INTO farmers (id, full_name, gender, province, district, llg, village, consent_given, created_by,"
        " device_id, created_at, updated_at, updated_by, version, received_from)"
        " VALUES ('slow-1', 'Slow Upload', 'MALE', 'East Sepik', 'Wewak', 'x', 'y', true, 'o', %s, now(), now(),"
        " 'o', 1, %s)",
        (a_id, a_id),
    )
    quick = farmer(a_id, full_name="Quick Upload")
    admin.post("/api/v1/sync/push", json={"farmers": [quick]}, headers=a)

    held = _pull(admin, b, cursor=cursor)
    assert held["farmers"] == []  # the quick one waits behind the slow one
    slow.commit()
    slow.close()
    both = _pull(admin, b, cursor=held["cursor"])
    assert {f["full_name"] for f in both["farmers"]} == {"Slow Upload", "Quick Upload"}
