"""Photo upload from phones, resumable in small chunks, and photo viewing in the dashboard.

Phones keep photos as compressed JPEGs (about 150-300 KB) named <uuid>.jpg; records refer to
them by that name. On a weak 2G link an upload often breaks part way, so a phone:

  1. asks how much of the photo the server already has:  GET  /api/v1/photos/{name}
  2. sends the rest in chunks, each naming its offset:   POST /api/v1/photos/{name}?offset=..&size=..&sha256=..

A chunk that does not start where the server's copy ends is refused with 409 and the
server's offset, so a lost reply never duplicates bytes. When the last byte arrives the
server checks the SHA-256 the phone declared and that the file is a JPEG, then keeps it.
Only the phone that started a photo can add to it.
"""

import hashlib
import re
from pathlib import Path
from typing import Annotated

from fastapi import APIRouter, HTTPException, Query, Request, status
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import FileResponse, JSONResponse

from .auth import Conn, Device, Staff

NAME_RE = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.jpg$")
MAX_PHOTO_BYTES = 8 * 1024 * 1024
MAX_CHUNK_BYTES = 1024 * 1024
JPEG_MAGIC = b"\xff\xd8\xff"

device_router = APIRouter(prefix="/api/v1/photos")
staff_router = APIRouter(prefix="/api/photos")


def _check_name(name: str) -> str:
    if not NAME_RE.match(name):
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Photo name must be <uuid>.jpg")
    return name


def photo_path(base: Path, name: str, partial: bool = False) -> Path:
    folder = base / name[:2]
    return folder / (name + ".part" if partial else name)


def _sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(65536), b""):
            h.update(block)
    return h.hexdigest()


@device_router.get("/{name}")
def photo_status(name: str, device_id: Device, conn: Conn) -> dict:
    _check_name(name)
    row = conn.execute(
        "SELECT device_id, size_bytes, received_bytes, complete FROM photos WHERE name = %s", (name,)
    ).fetchone()
    if row is None:
        return {"offset": 0, "complete": False}
    if row["device_id"] != device_id and not row["complete"]:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Another phone is uploading this photo")
    return {"offset": row["received_bytes"], "complete": row["complete"], "size": row["size_bytes"]}


def _append(conn, base: Path, name: str, device_id: str, offset: int, size: int, sha: str, chunk: bytes):
    part = photo_path(base, name, partial=True)
    final = photo_path(base, name)
    with conn.transaction():
        row = conn.execute(
            "SELECT device_id, size_bytes, sha256, received_bytes, complete FROM photos WHERE name = %s FOR UPDATE",
            (name,),
        ).fetchone()
        if row is not None and row["complete"]:
            return 200, {"offset": row["size_bytes"], "complete": True}
        if row is not None and row["device_id"] != device_id:
            raise HTTPException(status.HTTP_403_FORBIDDEN, "Another phone is uploading this photo")
        if row is None or row["size_bytes"] != size or row["sha256"] != sha:
            # New photo, or the phone re-made the file: start again from byte 0.
            conn.execute(
                "INSERT INTO photos (name, device_id, size_bytes, sha256) VALUES (%s, %s, %s, %s)"
                " ON CONFLICT (name) DO UPDATE SET size_bytes = EXCLUDED.size_bytes, sha256 = EXCLUDED.sha256,"
                " received_bytes = 0, started_at = now()",
                (name, device_id, size, sha),
            )
            received = 0
        else:
            received = row["received_bytes"]
        if offset != received:
            return 409, {"offset": received, "complete": False}
        if received + len(chunk) > size:
            raise HTTPException(422, "Chunk runs past the declared size")

        part.parent.mkdir(parents=True, exist_ok=True)
        mode = "r+b" if part.exists() and offset > 0 else "wb"
        with part.open(mode) as f:
            f.seek(offset)
            f.write(chunk)
            f.truncate()
        received += len(chunk)

        if received < size:
            conn.execute("UPDATE photos SET received_bytes = %s WHERE name = %s", (received, name))
            return 200, {"offset": received, "complete": False}

        with part.open("rb") as f:
            is_jpeg = f.read(3) == JPEG_MAGIC
        if not is_jpeg or _sha256(part) != sha:
            part.unlink(missing_ok=True)
            conn.execute("UPDATE photos SET received_bytes = 0 WHERE name = %s", (name,))
            reason = "not a JPEG" if not is_jpeg else "checksum does not match, send it again"
            return 422, {"offset": 0, "complete": False, "detail": reason}
        part.replace(final)
        conn.execute(
            "UPDATE photos SET received_bytes = %s, complete = true, completed_at = now() WHERE name = %s",
            (received, name),
        )
        return 200, {"offset": received, "complete": True}


@device_router.post("/{name}")
async def upload_chunk(
    name: str,
    request: Request,
    device_id: Device,
    conn: Conn,
    offset: Annotated[int, Query(ge=0, le=MAX_PHOTO_BYTES)],
    size: Annotated[int, Query(ge=1, le=MAX_PHOTO_BYTES)],
    sha256: Annotated[str, Query(pattern=r"^[0-9a-f]{64}$")],
):
    _check_name(name)
    chunk = await request.body()
    if not chunk:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Empty chunk")
    if len(chunk) > MAX_CHUNK_BYTES:
        raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "Chunk too large")
    base = request.app.state.settings.photo_dir
    code, body = await run_in_threadpool(_append, conn, base, name, device_id, offset, size, sha256, chunk)
    return JSONResponse(body, status_code=code)


@staff_router.get("/{name}")
def view_photo(name: str, request: Request, _: Staff, conn: Conn) -> FileResponse:
    _check_name(name)
    row = conn.execute("SELECT complete FROM photos WHERE name = %s", (name,)).fetchone()
    path = photo_path(request.app.state.settings.photo_dir, name)
    if row is None or not row["complete"] or not path.is_file():
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Photo not uploaded yet")
    return FileResponse(path, media_type="image/jpeg", headers={"Cache-Control": "private, max-age=86400"})
