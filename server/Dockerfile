FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PORT=8000

WORKDIR /srv

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY app ./app

# Usuario sin privilegios; /srv/app debe ser escribible para la base SQLite (aura.db).
RUN useradd --create-home --uid 10001 aura && chown -R aura:aura /srv
USER aura

EXPOSE 8000

# Render inyecta $PORT; en local cae a 8000. Health: GET /health.
CMD ["sh", "-c", "exec uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-8000} --proxy-headers --forwarded-allow-ips='*'"]
