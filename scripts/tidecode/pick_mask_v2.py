"""Pick the v2 whitening mask: v1 codewords read through the v2 mask (and back) must be far from every codeword."""
import itertools, random
PRIM = 0x25
EXP = [0] * 62; LOG = [0] * 32
x = 1
for i in range(31):
    EXP[i] = EXP[i + 31] = x; LOG[x] = i; x <<= 1
    if x & 32: x ^= PRIM
def mul(a, b): return 0 if a == 0 or b == 0 else EXP[LOG[a] + LOG[b]]
def inv(a): return EXP[(31 - LOG[a]) % 31]
def apow(e): return EXP[e % 31]
N, K, P = 15, 8, 7
H = [[apow(i * j) for i in range(N)] for j in range(P)]  # syndrome j: sum c_i a^(ij)

def solve(A, b):
    n = len(b); A = [r[:] for r in A]; b = b[:]
    for c in range(n):
        p = next((r for r in range(c, n) if A[r][c]), None)
        if p is None: return None
        A[c], A[p] = A[p], A[c]; b[c], b[p] = b[p], b[c]
        iv = inv(A[c][c])
        A[c] = [mul(v, iv) for v in A[c]]; b[c] = mul(b[c], iv)
        for r in range(n):
            if r != c and A[r][c]:
                f = A[r][c]
                A[r] = [A[r][k] ^ mul(f, A[c][k]) for k in range(n)]; b[r] ^= mul(f, b[c])
    return b

SUBS = list(itertools.combinations(range(N), K))
def distance(word):
    best = 0
    for S in SUBS:
        U = [i for i in range(N) if i not in S]
        rhs = []
        for j in range(P):
            s = 0
            for i in S: s ^= mul(word[i], H[j][i])
            rhs.append(s)
        A = [[H[j][u] for u in U] for j in range(P)]
        cu = solve(A, rhs)
        agree = K + sum(1 for u, v in zip(U, cu) if v == word[u])
        best = max(best, agree)
        if best >= N - 5: break  # distance ≤ 5: reject early
    return N - best

M1 = "010100101110110001110010111000110001000101100110101110010011110010001110011"
def syms(bits): return [int(bits[5 * s:5 * s + 5], 2) for s in range(N)]
rnd = random.Random(20261221)
found = None
for trial in range(2000):
    b = [rnd.randint(0, 1) for _ in range(75)]
    if not 35 <= sum(b) <= 40: continue
    m2 = ''.join(map(str, b))
    diff = ''.join('1' if a != c else '0' for a, c in zip(M1, m2))
    dd = distance(syms(diff))
    if dd >= 6:
        found = (m2, dd); print('trial', trial, 'distance', dd); break
print(found)
