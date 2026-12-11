"""全局配置：随机种子、模型参数、路径。所有数值必须与 docs/改进方案.md 表 3-1 一致。"""
from pathlib import Path

SEED_TUNING = 20261210
SEED_EVALUATION = 20261211

ANALYSIS_HOURS = 24
FORECAST_HOURS = 6
MIN_SAMPLES = 5
MAX_GAP_MINUTES = 180
TAU = 6.0
MIN_R_SQUARED = 0.5
WARNING_LEVEL = 42.00

MAX_POINTS = 500
SAMPLES_PER_SCENARIO = 30

ROOT = Path(__file__).resolve().parents[2]  # 项目根
DATA = ROOT / "test" / "modules" / "trend" / "data"
RESULTS = ROOT / "test" / "modules" / "trend" / "results"
