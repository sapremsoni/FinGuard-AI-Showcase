# Known issues and limitations

- Phase 17 verified a single-host deployment, rollback and restore on isolated
  loopback stacks. Public DNS, CA renewal, real SMTP relay, off-host backup
  storage, OS image vulnerability scanning, monitoring and production-scale
  recovery remain launch checks. [Deployment runbook](DEPLOYMENT.md)
- Phase 15 ended with 215,241 pending fraud jobs and an oldest job of 613.873
  seconds. Sustained full-model throughput, backlog drain time and concurrent
  SSE capacity are unverified. [Phase 15 evidence](TEST_REPORT.md#phase-15-verification-log)
- Fraud and forecasting validation uses synthetic data and fixtures. Real-world
  model quality and representativeness are unverified. The simulator moves
  synthetic balances. [Model card](ML_MODEL_CARD.md)
- Three Spring view-rendering advisories remain tracked. The Python
  Starlette test-client deprecation warning also remains. [Security controls](SECURITY.md)
- PDF support covers bounded text extraction. Scanned PDFs require a separate
  OCR workflow. [User guide](USER_GUIDE.md)
