# Build from the repository root (the dashboard is served by the same container):
#   docker build -f backend/Dockerfile -t spiceboard-api .
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 DASHBOARD_DIR=/srv/dashboard DATA_DIR=/data
WORKDIR /srv

COPY backend/requirements.txt ./requirements.txt
RUN pip install --no-cache-dir -r requirements.txt \
 && useradd --system --uid 10001 --no-create-home spiceboard \
 && mkdir -p /data && chown spiceboard /data

COPY backend/app ./app
COPY dashboard ./dashboard

USER spiceboard
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s \
  CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8000/healthz', timeout=4).status == 200 else 1)"

# --proxy-headers: the real client address comes from Caddy (or the Board's own proxy), so
# login rate-limiting counts the right IP. Only trust it when a proxy is actually in front.
CMD ["sh", "-c", "uvicorn app.asgi:app --host 0.0.0.0 --port 8000 --proxy-headers --forwarded-allow-ips=\"${FORWARDED_ALLOW_IPS:-127.0.0.1}\""]
