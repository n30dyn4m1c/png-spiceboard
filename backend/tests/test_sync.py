import psycopg

from .conftest import DB_URL, enroll_device, farmer, harvest, inspection, plot, purchase, visit


def _db(sql, *params):
    with psycopg.connect(DB_URL) as conn:
        return conn.execute(sql, params).fetchall()


def test_push_needs_an_enrolled_device(client):
    assert client.post("/api/v1/sync/push", json={}).status_code == 401
    r = client.post("/api/v1/sync/push", json={}, headers={"Authorization": "Bearer nonsense"})
    assert r.status_code == 401


def test_enrollment_code_is_single_use_and_normalised(admin):
    code = admin.post("/api/admin/enrollment-codes", json={"label": "Maprik phone"}).json()["code"]
    typed = code.lower().replace("-", " ")  # officers type it however they like
    r = admin.post("/api/v1/devices/enroll", json={"code": typed, "device_id": "dev-a"})
    assert r.status_code == 200
    assert r.json()["label"] == "Maprik phone"
    again = admin.post("/api/v1/devices/enroll", json={"code": code, "device_id": "dev-b"})
    assert again.status_code == 403
    assert admin.post("/api/v1/devices/enroll", json={"code": "ZZZZ-ZZZZ", "device_id": "x"}).status_code == 403


def test_revoked_device_cannot_upload(admin):
    device_id, headers = enroll_device(admin)
    assert admin.get("/api/v1/ping", headers=headers).json()["device_label"] == "Wewak phone 1"
    assert admin.post(f"/api/admin/devices/{device_id}/revoke").status_code == 204
    assert admin.post("/api/v1/sync/push", json={}, headers=headers).status_code == 401


def test_full_batch_is_stored_with_geometry(client, device):
    device_id, headers = device
    f = farmer(device_id)
    p = plot(device_id, f["id"])
    batch = {
        "officers": [{"id": "officer-1", "display_name": "John Officer", "role": "EXTENSION_OFFICER", "active": True}],
        "farmers": [f], "plots": [p], "visits": [visit(device_id, f["id"])],
        "harvests": [harvest(device_id, f["id"])], "purchases": [purchase(device_id, f["id"])],
        "inspections": [inspection(device_id, f["id"])],
    }
    r = client.post("/api/v1/sync/push", json=batch, headers=headers)
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["conflicts"] == []
    assert {a["table"] for a in body["accepted"]} == {"farmers", "plots", "visits", "harvests", "purchases", "inspections"}
    assert all(a["version"] == 1 for a in body["accepted"])

    row = _db("SELECT ST_X(geom), ST_Y(geom), ST_NPoints(boundary_geom), received_from FROM plots WHERE id = %s", p["id"])[0]
    assert row == (143.63, -3.55, 5, device_id)  # ring closed: 4 corners + first again
    assert _db("SELECT display_name, device_id FROM officers") == [("John Officer", device_id)]
    assert _db("SELECT topics FROM visits")[0][0] == ["POLLINATION", "CURING"]
    assert _db("SELECT last_seen_at IS NOT NULL FROM devices WHERE id = %s", device_id) == [(True,)]


def test_retry_of_same_upload_is_accepted_once(client, device):
    device_id, headers = device
    f = farmer(device_id)
    for _ in range(2):
        r = client.post("/api/v1/sync/push", json={"farmers": [f]}, headers=headers)
        assert r.json() == {"accepted": [{"table": "farmers", "id": f["id"], "version": 1}], "conflicts": []}
    assert _db("SELECT count(*) FROM farmers") == [(1,)]
    assert _db("SELECT count(*) FROM sync_conflicts") == [(0,)]


def test_newer_version_overwrites(client, device):
    device_id, headers = device
    f = farmer(device_id)
    client.post("/api/v1/sync/push", json={"farmers": [f]}, headers=headers)
    edited = {**f, "village": "Mushu", "version": 2, "updated_at": f["updated_at"] + 1000}
    r = client.post("/api/v1/sync/push", json={"farmers": [edited]}, headers=headers)
    assert r.json()["accepted"] == [{"table": "farmers", "id": f["id"], "version": 2}]
    assert _db("SELECT village, version FROM farmers") == [("Mushu", 2)]


def test_older_version_is_parked_as_conflict(client, device):
    device_id, headers = device
    f = farmer(device_id, version=3)
    client.post("/api/v1/sync/push", json={"farmers": [f]}, headers=headers)
    old = {**f, "village": "Old village", "version": 2}
    body = client.post("/api/v1/sync/push", json={"farmers": [old]}, headers=headers).json()
    assert body["accepted"] == []
    assert body["conflicts"][0]["kind"] == "STALE_VERSION"
    assert body["conflicts"][0]["version"] == 2
    assert _db("SELECT village FROM farmers") == [("Kairiru",)]
    assert _db("SELECT kind, incoming_version, stored_version FROM sync_conflicts") == [("STALE_VERSION", 2, 3)]


def test_competing_edit_with_same_version_is_parked(client, admin):
    device_a, headers_a = enroll_device(admin)
    device_b, headers_b = enroll_device(admin)
    f = farmer(device_a, version=2)
    client.post("/api/v1/sync/push", json={"farmers": [f]}, headers=headers_a)
    other = {**f, "village": "Somewhere else", "updated_by": "officer-2", "device_id": device_b}
    body = client.post("/api/v1/sync/push", json={"farmers": [other]}, headers=headers_b).json()
    assert [c["kind"] for c in body["conflicts"]] == ["COMPETING_EDIT"]
    assert _db("SELECT village FROM farmers") == [("Kairiru",)]


def test_invalid_records_do_not_block_the_rest(client, device):
    device_id, headers = device
    good = farmer(device_id)
    no_consent = farmer(device_id, consent_given=False)
    bad_enum = farmer(device_id, gender="UNKNOWN")
    lot = inspection(device_id, None)
    dup_lot = inspection(device_id, None, lot_code=lot["lot_code"])
    r = client.post("/api/v1/sync/push", json={"farmers": [good, no_consent, bad_enum], "inspections": [lot, dup_lot]},
                    headers=headers)
    body = r.json()
    assert {a["id"] for a in body["accepted"]} == {good["id"], lot["id"]}
    kinds = {c["id"]: (c["kind"], c["detail"]) for c in body["conflicts"]}
    assert kinds[no_consent["id"]][0] == "INVALID" and "consent" in kinds[no_consent["id"]][1]
    assert kinds[bad_enum["id"]][0] == "INVALID" and "gender" in kinds[bad_enum["id"]][1]
    assert kinds[dup_lot["id"]] == ("INVALID", "duplicate lot code")
    assert _db("SELECT count(*) FROM farmers") == [(1,)]
    assert _db("SELECT count(*) FROM sync_conflicts WHERE kind = 'INVALID'") == [(3,)]


def test_seconds_instead_of_milliseconds_is_rejected(client, device):
    device_id, headers = device
    f = farmer(device_id)
    f["created_at"] //= 1000
    body = client.post("/api/v1/sync/push", json={"farmers": [f]}, headers=headers).json()
    assert body["conflicts"][0]["kind"] == "INVALID"


def test_soft_delete_travels_as_new_version(client, device):
    device_id, headers = device
    f = farmer(device_id)
    client.post("/api/v1/sync/push", json={"farmers": [f]}, headers=headers)
    client.post("/api/v1/sync/push", json={"farmers": [{**f, "deleted": True, "version": 2}]}, headers=headers)
    assert _db("SELECT deleted FROM farmers") == [(True,)]


def test_oversized_push_is_refused(client, device):
    device_id, headers = device
    f = farmer(device_id)
    r = client.post("/api/v1/sync/push", json={"farmers": [f] * 2001}, headers=headers)
    assert r.status_code == 413


def test_plot_with_two_corners_has_no_polygon(client, device):
    device_id, headers = device
    p = plot(device_id, "farmer-x", boundary=[{"lat": -3.5, "lng": 143.6}, {"lat": -3.6, "lng": 143.7}])
    client.post("/api/v1/sync/push", json={"plots": [p]}, headers=headers)
    assert _db("SELECT boundary_geom IS NULL, jsonb_array_length(boundary) FROM plots") == [(True, 2)]
