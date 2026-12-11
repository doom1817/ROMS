"""7 类合成序列生成器（纯标准库，可复现）。

坐标约定：x = WINDOW_END - t，x 为"距窗口右端的小时数"，往回为正，外推为负。
水位模型 h(x) = beta0 + beta1*x + beta2*x^2：beta1 < 0 表示上涨，beta2 > 0 表示加速。
窗口 t=0..24 为模型可见观测，t=25..30 为隐藏真值，用于评价。
"""
import csv
import json
import random

from .config import (ANALYSIS_HOURS, DATA, FORECAST_HOURS, MIN_SAMPLES,
                     SAMPLES_PER_SCENARIO, WARNING_LEVEL)

WINDOW_END = ANALYSIS_HOURS
HORIZON = ANALYSIS_HOURS + FORECAST_HOURS
SCENARIOS = ["steady_rise", "accelerating", "decelerating", "flat",
             "falling", "oscillating", "missing"]


def _base_for_rise(rate, curvature):
    """反推 beta0，使 6 小时后真值落在警戒线附近（41.7~42.3）。"""
    target = WARNING_LEVEL + random.uniform(-0.25, 0.25)
    x_future = -FORECAST_HOURS
    return target - (-rate) * x_future - curvature * x_future ** 2


def _level(t, beta0, beta1, beta2, oscillation=0.0, phase=0.0):
    x = WINDOW_END - t
    value = beta0 + beta1 * x + beta2 * x * x
    if oscillation:
        value += oscillation * __import__("math").sin(2 * __import__("math").pi * t / 6 + phase)
    return value


def generate_series(scenario, seed_index, seed):
    rng = random.Random(seed + seed_index * 7919)
    sid = f"{'T' if seed == 20261210 else 'E'}-{scenario[:4].upper()}-{seed_index:02d}"

    oscillation = 0.0
    phase = rng.uniform(0, 6.28)
    if scenario == "steady_rise":
        rate, curvature = rng.uniform(0.05, 0.11), 0.0
        beta0 = _base_for_rise(rate, curvature)
        beta1, beta2 = -rate, curvature
    elif scenario == "accelerating":
        # 24h 窗口下曲率的远端贡献为 curvature*24^2，必须控制在 0.5m 量级，
        # 否则历史水位被抬到警戒线以上，序列失去"当前未越限"的前提。
        rate, curvature = rng.uniform(0.04, 0.07), rng.uniform(0.0004, 0.0008)
        beta0 = _base_for_rise(rate, curvature)
        beta1, beta2 = -rate, curvature
    elif scenario == "decelerating":
        rate, curvature = rng.uniform(0.08, 0.12), -rng.uniform(0.002, 0.004)
        beta0 = _base_for_rise(rate, curvature)
        beta1, beta2 = -rate, curvature
    elif scenario == "flat":
        beta0, beta1, beta2 = 40.5 + rng.uniform(-0.3, 0.3), 0.0, 0.0
    elif scenario == "falling":
        beta0, beta1, beta2 = 42.4 + rng.uniform(-0.2, 0.2), rng.uniform(0.05, 0.10), 0.0
    elif scenario == "oscillating":
        beta0, beta1, beta2 = 41.2, 0.0, 0.0
        oscillation = 0.35
    else:  # missing：先按上涨生成，再随机挖空
        rate, curvature = rng.uniform(0.05, 0.10), 0.0
        beta0 = _base_for_rise(rate, curvature)
        beta1, beta2 = -rate, curvature

    observations, truth = [], []
    missing = set()
    if scenario == "missing":
        missing = set(rng.sample(range(4, 21), rng.randint(8, 12)))

    for t in range(HORIZON + 1):
        clean = _level(t, beta0, beta1, beta2, oscillation, phase)
        truth.append((t, clean))
        if t <= WINDOW_END and t not in missing:
            noise = rng.gauss(0, 0.015)
            observations.append((t, clean + noise))

    crossed_at = None
    for t in range(WINDOW_END + 1, HORIZON + 1):
        if truth[t][1] >= WARNING_LEVEL:
            crossed_at = t
            break

    return {
        "series_id": sid,
        "scenario": scenario,
        "observations": observations,
        "truth": truth,
        "crossed_at_h": crossed_at,
        "beta": (beta0, beta1, beta2),
    }


def write_split(seed, split, count=SAMPLES_PER_SCENARIO):
    target = DATA / split
    target.mkdir(parents=True, exist_ok=True)
    meta_path, obs_path, truth_path = target / "meta.csv", target / "observations.csv", target / "truth.csv"
    with meta_path.open("w", encoding="utf-8", newline="") as fm, \
         obs_path.open("w", encoding="utf-8", newline="") as fo, \
         truth_path.open("w", encoding="utf-8", newline="") as ft:
        meta_w = csv.writer(fm)
        obs_w = csv.writer(fo)
        truth_w = csv.writer(ft)
        meta_w.writerow(["series_id", "scenario", "crossed_at_h", "beta0", "beta1", "beta2"])
        obs_w.writerow(["series_id", "time_h", "water_level_m"])
        truth_w.writerow(["series_id", "time_h", "water_level_m"])
        for scenario in SCENARIOS:
            for i in range(count):
                s = generate_series(scenario, i, seed)
                meta_w.writerow([s["series_id"], scenario, s["crossed_at_h"] or "", *s["beta"]])
                for t, h in s["observations"]:
                    obs_w.writerow([s["series_id"], t, f"{h:.4f}"])
                for t, h in s["truth"]:
                    truth_w.writerow([s["series_id"], t, f"{h:.4f}"])
    print(f"{split}: {len(SCENARIOS) * count} 条序列 -> {target}")


def write_edge():
    target = DATA / "edge"
    target.mkdir(parents=True, exist_ok=True)
    cases = [
        ("samples_4", 4, 60, 0.0),
        ("samples_5", 5, 60, 0.0),
        ("samples_6", 6, 60, 0.0),
        ("gap_180", 10, 180, 0.0),
        ("gap_181", 10, 181, 0.0),
    ]
    with (target / "cases.csv").open("w", encoding="utf-8", newline="") as f:
        w = csv.writer(f)
        w.writerow(["case", "samples", "gap_minutes", "note"])
        for name, n, gap, _ in cases:
            w.writerow([name, n, gap, "边界用例，期望见 evaluate.py"])


if __name__ == "__main__":
    write_split(20261210, "tuning")
    write_split(20261211, "evaluation")
    write_edge()
