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

## 多重拦截与横向偏移

新增 quarterColumnTolerance，默认关闭，必须配合 interceptCenters。仅在弹道经过各行的瞬间比较水平列差，边界包含四分之一列。每行至多一个中心满足条件，按行选最近的存活挡路者。此为敏感性实验，未建模真实碰撞半径、弹速或移动。

复算时用上段 Python，将 product(range(2), repeat=4) 换为 product(range(2), range(2), range(2), range(3))，拦截判断改成以下表达式。双倍水平坐标下四分之一列对应半个单位。

```python
    if ray and 2*abs((b-u)*(e-v)-(d-u)*(c-v)) <= (ray-1)*abs(e-v):
        return False
```

ray 为 0、1、2 分别代表直击、中心共线、四分之一列。对照 672 种情形，原全胜格 (2,5)、(2,6)、(3,5) 现在都为 22/24 胜，却分别有 2、1、2 场比基线差。仍全胜的是 (1,6)、(3,6)。行列均从 0 开始，不能换算为真实胜率。

另外以三名共线敌人测试全部六种敌方优先级。前中后排每次伤害为 3、2、1，血量各 1。己方 11 血，每轮击杀一人，从前向后依次命中累计承伤 10，直击后排则第二轮累计承伤 11。借此检查迭代顺序与已死亡阻挡者是否改变结果。
