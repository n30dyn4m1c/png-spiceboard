import hashlib
import os
import uuid

from .conftest import enroll_device, purchase


def _jpeg(size: int = 300_000) -> bytes:
    return b"\xff\xd8\xff\xe0" + os.urandom(size - 4)


def _send(client, headers, name, data, offset, chunk=64 * 1024):
    sha = hashlib.sha256(data).hexdigest()
    r = client.post(f"/api/v1/photos/{name}", params={"offset": offset, "size": len(data), "sha256": sha},
                    content=data[offset:offset + chunk], headers={**headers, "Content-Type": "application/octet-stream"})
    return r


def test_resumable_upload_and_viewing(admin, device):
    device_id, headers = device
    name = f"{uuid.uuid4()}.jpg"
    data = _jpeg()

    assert admin.get(f"/api/v1/photos/{name}", headers=headers).json() == {"offset": 0, "complete": False}
    r = _send(admin, headers, name, data, 0)
    assert r.json() == {"offset": 65536, "complete": False}
    # The connection drops; the phone asks where to resume.
    status = admin.get(f"/api/v1/photos/{name}", headers=headers).json()
    assert status["offset"] == 65536
    # A chunk from the wrong place (a lost reply, resent) is refused with the right offset.
    r = _send(admin, headers, name, data, 0)
    assert r.status_code == 409 and r.json()["offset"] == 65536
    offset = 65536
    while True:
        r = _send(admin, headers, name, data, offset)
        assert r.status_code == 200, r.text
        offset = r.json()["offset"]
        if r.json()["complete"]:
            break
    assert offset == len(data)
    # Sending again after completion is harmless.
    assert _send(admin, headers, name, data, 0).json()["complete"] is True

    view = admin.get(f"/api/photos/{name}")
    assert view.status_code == 200 and view.content == data and view.headers["content-type"] == "image/jpeg"

    # The dashboard links a purchase's receipt only once it has arrived.
    p = purchase(device_id, None, receipt_photo=name)
    admin.post("/api/v1/sync/push", json={"purchases": [p]}, headers=headers)
    rows = admin.get("/api/dashboard/recent-purchases").json()["rows"]
    assert rows[0]["receipt_photo"] == name
    assert admin.get("/api/dashboard/summary").json()["sync"]["photos"] == 1


def test_bad_checksum_and_non_jpeg_restart(admin, device):
    _, headers = device
    name = f"{uuid.uuid4()}.jpg"
    data = _jpeg(1000)
    r = admin.post(f"/api/v1/photos/{name}", params={"offset": 0, "size": 1000, "sha256": "0" * 64},
                   content=data, headers=headers)
    assert r.status_code == 422 and r.json()["offset"] == 0
    png = b"\x89PNG" + os.urandom(996)
    r = _send(admin, headers, name, png, 0)
    assert r.status_code == 422 and "JPEG" in r.json()["detail"]
    assert admin.get(f"/api/photos/{name}").status_code == 404


def test_photo_rules(admin, device):
    _, headers = device
    _, other = enroll_device(admin, "phone-2")
    name = f"{uuid.uuid4()}.jpg"
    data = _jpeg(200_000)
    _send(admin, headers, name, data, 0)
    # Another phone may not add to it.
    assert _send(admin, other, name, data, 65536).status_code == 403
    assert admin.get("/api/v1/photos/../../etc/passwd.jpg", headers=headers).status_code in (400, 404)
    assert admin.get("/api/v1/photos/abc.jpg", headers=headers).status_code == 400
    assert admin.post(f"/api/v1/photos/{name}", params={"offset": 0, "size": 10, "sha256": "a" * 64},
                      content=b"x" * 20, headers=headers).status_code == 422  # restarted, then past the size
    assert admin.post(f"/api/v1/photos/{name}", params={"offset": 0, "size": 10, "sha256": "a" * 64},
                      content=b"x" * 5).status_code == 401
    # Exporters and the public cannot see field photos.
    admin.post("/api/auth/logout")
    assert admin.get(f"/api/photos/{name}").status_code == 401
