FROM python:3.12.12-slim-bookworm@sha256:593bd06efe90efa80dc4eee3948be7c0fde4134606dd40d8dd8dbcade98e669c
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /app
COPY requirements.txt ./
RUN python -m pip install --no-cache-dir --require-hashes -r requirements.txt
COPY fraud_training fraud_training
RUN python -m pip install --no-cache-dir -r fraud_training/requirements.txt \
    && python -m pip check \
    && OPENBLAS_NUM_THREADS=1 OMP_NUM_THREADS=1 python -m fraud_training.live /app/fraud-live.joblib
ENV FINGUARD_FRAUD_BUNDLE=/app/fraud-live.joblib OPENBLAS_NUM_THREADS=1 OMP_NUM_THREADS=1
COPY --chown=10001:10001 app app
USER 10001:10001
EXPOSE 8000
CMD ["python", "-m", "uvicorn", "app.main:app_factory", "--factory", "--host", "0.0.0.0", "--port", "8000"]
