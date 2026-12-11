"""评价指标：MAE / BIAS / PICP / 提前量 / 误报 / 漏报 / 不可估计次数。"""
import statistics

from .config import FORECAST_HOURS, WARNING_LEVEL


def summarize(records):
    """records: [{scenario, strategy, predicted, true_value, lower, upper,
                 estimable, crossed_at_h, signal_h}]"""
    result = {}
    for scenario in sorted({r["scenario"] for r in records}):
        for strategy in ("A", "B"):
            group = [r for r in records
                     if r["scenario"] == scenario and r["strategy"] == strategy]
            if not group:
                continue
            measurable = [r for r in group if r["estimable"] and r.get("predicted") is not None]
            errors = [r["predicted"] - r["true_value"] for r in measurable]
            with_interval = [r for r in measurable
                             if r.get("lower") is not None and r.get("upper") is not None]
            covered = [r for r in with_interval
                       if r["lower"] <= r["true_value"] <= r["upper"]]
            leads = [r["crossed_at_h"] - r["signal_h"] for r in group
                     if r.get("crossed_at_h") is not None and r.get("signal_h") is not None]
            false_alarms = sum(1 for r in group
                               if r.get("signal_h") is not None
                               and r.get("crossed_at_h") is None)
            misses = sum(1 for r in group
                         if r.get("crossed_at_h") is not None
                         and r.get("signal_h") is None)
            unavailable = sum(1 for r in group if not r["estimable"])
            result[(scenario, strategy)] = {
                "count": len(group),
                "lead_hours": round(statistics.mean(leads), 2) if leads else 0.0,
                "false_alarms": false_alarms,
                "misses": misses,
                "unavailable": unavailable,
                "mae": round(statistics.mean(abs(e) for e in errors), 4) if errors else None,
                "bias": round(statistics.mean(errors), 4) if errors else None,
                "picp": round(len(covered) / len(with_interval), 3) if with_interval else None,
            }
    return result
