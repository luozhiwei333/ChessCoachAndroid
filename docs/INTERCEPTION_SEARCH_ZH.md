# 合成站位搜索中的首击拦截对照

SyntheticInterceptionTest 使用两次同时齐射。己方单人 5 血 2 攻，敌方前排 x 在 (0,0)，1 血 1 攻只出手一次；后排 y 在 (1,0) 或 (1,1)，2 血 2 攻连续出手。射程覆盖全场，瞄准最远，同距枚举两个优先级。两种行偏移和两种接触假设合计 16 种情形。只要首击命中 y 即胜，否则同归于尽。

以下独立枚举使用双倍水平坐标，格心精确共线时前排拦截。输出 -1 表示至少一场退步，其他为胜场数。28 格中有 5 格全胜，不能把情形计数解释成真实概率。

```python
from itertools import product

def wins(row, col, rear, shift, reverse, ray):
    def point(r, c):
        return 2*c + (r+shift)%2, r
    u,v = point(4+row,col)
    b,c = point(3,6)
    d,e = point(2,6-rear)
    def distance(x,y):
        return max(abs(y-v), (abs(x-u)+abs(y-v))//2)
    dx,dy = distance(b,c),distance(d,e)
    if ray and (b-u)*(e-v)==(d-u)*(c-v):
        return False
    return dy>dx or (dy==dx and reverse)

def vector(row,col):
    return [wins(row,col,*case) for case in product(range(2), repeat=4)]

base = vector(0,0)
for row in range(4):
    for col in range(7):
        v = vector(row,col)
        print(-1 if any(x>y for x,y in zip(base,v)) else sum(v), end=" ")
    print()
```

从 (0,0) 移到 (0,5) 后胜场从 8 增至 10，但原本能胜的两场变成同归于尽。逐场保护拒绝这个方案。未模拟弹道宽度、真实技能、移动或客户端碰撞。
