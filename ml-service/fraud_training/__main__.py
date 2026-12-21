"""Train the FinGuard Phase 8 baseline on 50,000 synthetic transactions."""

import argparse
import os
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=Path("runtime-data/fraud"))
    args = parser.parse_args()

    # Set limits before importing NumPy, SciPy or scikit-learn.
    for setting in ("OMP_NUM_THREADS", "OPENBLAS_NUM_THREADS", "MKL_NUM_THREADS", "BLIS_NUM_THREADS"):
        os.environ[setting] = "1"
    from fraud_training.train import run

    print(run(args.output))


if __name__ == "__main__":
    main()
