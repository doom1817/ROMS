"""与 Java TrendDomainService 等价的 Python 实现，用于交叉验证与批量实验。
坐标、权重、退化判据、区间公式与 docs/改进方案.md 第 3 章一致。"""
import math
from .config import (TAU, MIN_SAMPLES, MAX_GAP_MINUTES, MIN_R_SQUARED,
                     FORECAST_HOURS, WARNING_LEVEL)


def _inverse(matrix):
    """高斯-约当求逆（带主元），奇异返回 None。"""
    n = len(matrix)
    aug = [list(row) + [1.0 if i == j else 0.0 for j in range(n)]
           for i, row in enumerate(matrix)]
    for col in range(n):
        pivot = max(range(col, n), key=lambda r: abs(aug[r][col]))
        if abs(aug[pivot][col]) < 1e-10:
            return None
        aug[col], aug[pivot] = aug[pivot], aug[col]
        divisor = aug[col][col]
        aug[col] = [v / divisor for v in aug[col]]
        for r in range(n):
            if r == col:
                continue
            factor = aug[r][col]
            if factor:
                aug[r] = [a - factor * b for a, b in zip(aug[r], aug[col])]
    return [row[n:] for row in aug]


def _predict(beta, x):
    return sum(coef * x ** i for i, coef in enumerate(beta))


def _fit(xs, ys, ws, degree):
    p = degree + 1
    info = [[0.0] * p for _ in range(p)]
    rhs = [0.0] * p
    for x, y, w in zip(xs, ys, ws):
        basis = [x ** i for i in range(p)]
        for r in range(p):
            rhs[r] += w * basis[r] * y
            for c in range(p):
                info[r][c] += w * basis[r] * basis[c]
    inverse = _inverse(info)
    if inverse is None:
        return None
    beta = [sum(inverse[r][c] * rhs[c] for c in range(p)) for r in range(p)]
    mean_y = sum(w * y for w, y in zip(ws, ys)) / sum(ws)
    ssr = sum(w * (y - _predict(beta, x)) ** 2 for x, y, w in zip(xs, ys, ws))
    sst = sum(w * (y - mean_y) ** 2 for y, w in zip(ys, ws))
    r2 = 1.0 if sst < 1e-12 else 1 - ssr / sst
    return {"beta": beta, "r2": r2, "inverse": inverse, "ssr": ssr}


def estimate(observations, warning_level=WARNING_LEVEL, tau=TAU,
             min_samples=MIN_SAMPLES, max_gap=MAX_GAP_MINUTES,
             min_r2=MIN_R_SQUARED, forecast=FORECAST_HOURS):
    """observations: [(time_h, water_level_m)]，返回与 TrendHintVO 等价的 dict。"""
    if not observations:
        return {"estimable": False, "reasonCode": "NO_DATA"}
    samples = sorted(observations, key=lambda p: p[0])
    n = len(samples)
    if n < min_samples:
        return {"estimable": False, "reasonCode": "TOO_FEW_SAMPLES"}
    if warning_level is None:
        return {"estimable": False, "reasonCode": "NO_THRESHOLD"}
    for i in range(1, n):
        if (samples[i][0] - samples[i - 1][0]) * 60 > max_gap:
            return {"estimable": False, "reasonCode": "GAP_TOO_LARGE"}

    current = samples[-1][1]
    if current >= warning_level:
        return {"estimable": False, "reasonCode": "ALREADY_EXCEEDED"}

    latest = samples[-1][0]
    xs = [latest - t for t, _ in samples]
    ys = [h for _, h in samples]
    ws = [math.exp(-x / tau) for x in xs]

    quadratic = _fit(xs, ys, ws, 2)
    linear = _fit(xs, ys, ws, 1)
    fallback = False
    if quadratic and n >= 6:
        variance = quadratic["ssr"] / max(1, n - 3)
        curvature_se = math.sqrt(max(0, variance * quadratic["inverse"][2][2]))
        insignificant = (curvature_se <= 0 or
                         abs(quadratic["beta"][2]) / curvature_se < 2.0)
        not_better = linear and linear["r2"] >= quadratic["r2"] - 0.02
        fallback = insignificant or not_better
    chosen = linear if (fallback or quadratic is None) and linear else quadratic
    if chosen is None:
        return {"estimable": False, "reasonCode": "WEAK_FIT"}
    strategy = "LINEAR_FALLBACK" if chosen is linear else "QUADRATIC"
    if chosen["r2"] < min_r2:
        return {"estimable": False, "reasonCode": "WEAK_FIT"}

    beta = chosen["beta"]
    rate = -beta[1]
    if rate <= 0:
        return {"estimable": False, "reasonCode": "NOT_RISING"}

    future_x = -forecast
    value = _predict(beta, future_x)
    h = [future_x ** i for i in range(len(beta))]
    leverage = sum(h[i] * chosen["inverse"][i][j] * h[j]
                   for i in range(len(h)) for j in range(len(h)))
    variance = chosen["ssr"] / max(1, n - len(beta))
    delta = 1.96 * math.sqrt(max(0, variance * (1 + leverage)))
    return {
        "estimable": True,
        "reasonCode": None,
        "strategy": strategy,
        "slope": rate,
        "r2": chosen["r2"],
        "curvature": beta[2] if len(beta) > 2 else 0.0,
        "forecast": value,
        "lower": value - delta,
        "upper": value + delta,
        "leadHours": math.floor((warning_level - current) / rate),
        "sampleCount": n,
    }
