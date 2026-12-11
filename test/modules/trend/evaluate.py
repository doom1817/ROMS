"""入口：在评估集上跑两种策略，输出 metrics.json / detail.csv 与表 3-4 数据。"""
import csv
import json
import sys
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))

from common.config import DATA, FORECAST_HOURS, RESULTS, WARNING_LEVEL
from common.metrics import summarize
from common.model import estimate

SCENARIO_NAMES = {
    "steady": "匀速上涨", "acce": "加速上涨", "dece": "减速上涨", "flat": "平稳",
    "fall": "回落", "osci": "波动", "miss": "数据缺失",
}


def _read_csv(path):
    with path.open(encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


def _scenario_name(code):
    for prefix, name in SCENARIO_NAMES.items():
        if code.startswith(prefix):
            return name
    return code


def main(split="evaluation"):
    folder = DATA / split
    meta = {r["series_id"]: r for r in _read_csv(folder / "meta.csv")}
    observations = defaultdict(list)
    for row in _read_csv(folder / "observations.csv"):
        observations[row["series_id"]].append((int(row["time_h"]), float(row["water_level_m"])))
    truth = defaultdict(dict)
    for row in _read_csv(folder / "truth.csv"):
        truth[row["series_id"]][int(row["time_h"])] = float(row["water_level_m"])

    records = []
    detail = []
    for sid, obs in sorted(observations.items()):
        item = meta[sid]
        crossed = int(item["crossed_at_h"]) if item["crossed_at_h"] else None
        future_truth = truth[sid][max(truth[sid])]
        current = obs[-1][1]

        # 策略 B：加权二次趋势提示
        b = estimate(obs)
        b_signal = 24 if b["estimable"] and b["forecast"] >= WARNING_LEVEL else None
        records.append({
            "scenario": _scenario_name(item["scenario"]), "strategy": "B",
            "predicted": b.get("forecast"), "true_value": future_truth,
            "lower": b.get("lower"), "upper": b.get("upper"),
            "estimable": b["estimable"], "crossed_at_h": crossed, "signal_h": b_signal,
        })
        detail.append({"series_id": sid, "strategy": "B", "reason": b.get("reasonCode", ""),
                       "estimate": json.dumps(b, ensure_ascii=False)})

        # 策略 A：仅阈值判断，用窗口内最新水位作为"未来估计"以计算偏差
        threshold_hit = next((t for t, h in obs if h >= WARNING_LEVEL), None)
        records.append({
            "scenario": _scenario_name(item["scenario"]), "strategy": "A",
            "predicted": current, "true_value": future_truth,
            "lower": None, "upper": None,
            "estimable": True, "crossed_at_h": crossed, "signal_h": threshold_hit,
        })

    metrics = summarize(records)
    RESULTS.mkdir(parents=True, exist_ok=True)
    (RESULTS / "metrics.json").write_text(
        json.dumps({f"{k[0]}|{k[1]}": v for k, v in metrics.items()},
                   ensure_ascii=False, indent=2), encoding="utf-8")
    with (RESULTS / "detail.csv").open("w", encoding="utf-8", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["series_id", "strategy", "reason", "estimate"])
        w.writeheader()
        w.writerows(detail)

    print("\n表 3-4 对比实验结果（评估集 B）")
    print("| 序列类型 | 策略 | 提前量均值(h) | 误报数 | 漏报数 | 不可估计数 | BIAS(m) | PICP |")
    print("| --- | --- | --- | --- | --- | --- | --- | --- |")
    for scenario in SCENARIO_NAMES.values():
        for strategy in ("A", "B"):
            m = metrics.get((scenario, strategy))
            if not m:
                continue
            print(f"| {scenario} | {strategy} | {m['lead_hours']} | {m['false_alarms']} | "
                  f"{m['misses']} | {m['unavailable']} | {m['bias']} | {m['picp']} |")
    print(f"\n结果已写入 {RESULTS}")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "evaluation")
