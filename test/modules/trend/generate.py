"""入口：生成调参集 A / 评估集 B / 边界用例。"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))

from common.generator import write_edge, write_split

if __name__ == "__main__":
    write_split(20261210, "tuning")
    write_split(20261211, "evaluation")
    write_edge()
    print("生成完成")
