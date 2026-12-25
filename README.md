# FinGuard AI

FinGuard AI is a personal finance dashboard with transaction tracking, financial planning, and advisory fraud monitoring.

## Live Demo

[Open FinGuard AI](https://finguard-demo.onrender.com)

Open the demo in your browser and create a test account. Use only synthetic transactions. The free hosting plan may take a moment to start after inactivity.

## Features

- Financial accounts, transaction history, statement imports, budgets, and savings goals
- Subscription tracking, spending analytics, and forecasts with uncertainty ranges
- A virtual banking simulator with a separate synthetic ledger
- Fraud monitoring with model and rule explanations and owner-scoped feedback
- Financial assistant, notifications, and administration

The stack uses React and TypeScript, Java 21 and Spring Boot, Python and FastAPI, PostgreSQL, and Docker Compose.

## Run the demo locally

Install Docker with Compose v2, Python 3, and OpenSSL. On Windows, use Ubuntu on WSL2 with Docker Desktop integration enabled.

```sh
git clone https://github.com/sapremsoni/FinGuard-AI-Showcase.git
cd FinGuard-AI-Showcase
./scripts/init-dev-env.sh
docker compose up --build --wait
```

Open the app, register a test account, and add synthetic income and expenses. Use the Simulator to try virtual banking. [Open FinGuard locally](http://127.0.0.1:3000)

## Deployment and verification

Phase 17 deployment verification ran on private, loopback-only HTTPS staging with synthetic data. Verification covered sign-in, owner isolation, exact ledger amounts, restart persistence, and authenticated backup recovery. Fraud scores and forecasts are advisory. Model accuracy on real financial data remains unverified. [Deployment runbook](docs/DEPLOYMENT.md) · [Verification report](docs/TEST_REPORT.md)

Source snapshot from Phase 17 commit `7ec5e93733a94e5d33aaa246b6ca3be21d93a6c5`.
