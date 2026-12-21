//! X25519 (RFC 7748) 密钥协商：纯 Rust 零依赖实现，51-bit limbs 域运算 + Montgomery ladder。
//! 1.0.23 用于「更厉害的加密系统」：双方只交换公钥即可派生同一会话密钥，
//! 不再靠二维码传递会话密钥本身；配合 HKDF 与 SECURE3 认证密文获得前向保密链路。

use crate::crypto::hex;

const M: u64 = (1u64 << 51) - 1;
/// p = 2^255-19 的 51-bit limbs 表示
const P: Fe = [M - 18, M, M, M, M];
const A24: u64 = 121665;

type Fe = [u64; 5];

fn one() -> Fe { [1, 0, 0, 0, 0] }
fn zero() -> Fe { [0, 0, 0, 0, 0] }

fn carry(mut t: [u128; 5]) -> Fe {
    let mut c = t[0] >> 51; t[0] &= M as u128; t[1] += c;
    c = t[1] >> 51; t[1] &= M as u128; t[2] += c;
    c = t[2] >> 51; t[2] &= M as u128; t[3] += c;
    c = t[3] >> 51; t[3] &= M as u128; t[4] += c;
    c = t[4] >> 51; t[4] &= M as u128; t[0] += c * 19;
    c = t[0] >> 51; t[0] &= M as u128; t[1] += c;
    [t[0] as u64, t[1] as u64, t[2] as u64, t[3] as u64, t[4] as u64]
}

fn add(a: Fe, b: Fe) -> Fe {
    carry([a[0] as u128 + b[0] as u128, a[1] as u128 + b[1] as u128,
           a[2] as u128 + b[2] as u128, a[3] as u128 + b[3] as u128,
           a[4] as u128 + b[4] as u128])
}

fn sub(a: Fe, b: Fe) -> Fe {
    // a - b + 2p，保证非负后再 carry
    carry([a[0] as u128 + 2 * P[0] as u128 - b[0] as u128,
           a[1] as u128 + 2 * P[1] as u128 - b[1] as u128,
           a[2] as u128 + 2 * P[2] as u128 - b[2] as u128,
           a[3] as u128 + 2 * P[3] as u128 - b[3] as u128,
           a[4] as u128 + 2 * P[4] as u128 - b[4] as u128])
}

#[inline]
fn mul(a: Fe, b: Fe) -> Fe {
    let (a0, a1, a2, a3, a4) = (a[0] as u128, a[1] as u128, a[2] as u128, a[3] as u128, a[4] as u128);
    let (b0, b1, b2, b3, b4) = (b[0] as u128, b[1] as u128, b[2] as u128, b[3] as u128, b[4] as u128);
    let (b1_19, b2_19, b3_19, b4_19) = (b1 * 19, b2 * 19, b3 * 19, b4 * 19);
    carry([
        a0 * b0 + a1 * b4_19 + a2 * b3_19 + a3 * b2_19 + a4 * b1_19,
        a0 * b1 + a1 * b0 + a2 * b4_19 + a3 * b3_19 + a4 * b2_19,
        a0 * b2 + a1 * b1 + a2 * b0 + a3 * b4_19 + a4 * b3_19,
        a0 * b3 + a1 * b2 + a2 * b1 + a3 * b0 + a4 * b4_19,
        a0 * b4 + a1 * b3 + a2 * b2 + a3 * b1 + a4 * b0,
    ])
}

fn sq(a: Fe) -> Fe { mul(a, a) }

fn ge_p(f: Fe) -> bool {
    for i in (0..5).rev() {
        if f[i] != P[i] { return f[i] > P[i]; }
    }
    true
}

fn sub_p(f: &mut Fe) {
    let mut borrow = 0i128;
    for i in 0..5 {
        let mut x = f[i] as i128 - P[i] as i128 - borrow;
        if x < 0 { x += 1i128 << 51; borrow = 1; } else { borrow = 0; }
        f[i] = x as u64;
    }
}

fn reduce(mut f: Fe) -> Fe {
    f = carry([f[0] as u128, f[1] as u128, f[2] as u128, f[3] as u128, f[4] as u128]);
    f = carry([f[0] as u128, f[1] as u128, f[2] as u128, f[3] as u128, f[4] as u128]);
    if ge_p(f) { sub_p(&mut f); }
    if ge_p(f) { sub_p(&mut f); }
    f
}

fn load8(b: &[u8]) -> u64 {
    u64::from_le_bytes([b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7]])
}

fn from_bytes(inp: &[u8; 32]) -> Fe {
    let mut u = *inp;
    u[31] &= 127;   // 忽略最高位（X25519 约定）
    [load8(&u[0..8]) & M,
     (load8(&u[6..14]) >> 3) & M,
     (load8(&u[12..20]) >> 6) & M,
     (load8(&u[19..27]) >> 1) & M,
     (load8(&u[24..32]) >> 12) & M]
}

fn to_bytes(f: Fe) -> [u8; 32] {
    let f = reduce(f);
    let mut s = [0u8; 32];
    for j in 0..32 {
        let bit = j * 8;
        let limb = bit / 51;
        let off = bit % 51;
        let mut v = f[limb] >> off;
        if off > 43 && limb + 1 < 5 { v |= f[limb + 1] << (51 - off); }
        s[j] = (v & 0xff) as u8;
    }
    s
}

/// z^(p-2)：费马小定理求逆，2^255-21 的二进制幂
fn invert(z: Fe) -> Fe {
    let mut exp = [0xffu8; 32];
    exp[0] = 0xeb;    // 2^255 - 21，小端
    exp[31] = 0x7f;
    let mut r = one();
    for i in (0..255).rev() {
        r = sq(r);
        if (exp[i / 8] >> (i % 8)) & 1 == 1 { r = mul(r, z); }
    }
    r
}

fn cswap(swap: u64, a: &mut Fe, b: &mut Fe) {
    let mask = 0u64.wrapping_sub(swap);
    for i in 0..5 {
        let x = mask & (a[i] ^ b[i]);
        a[i] ^= x; b[i] ^= x;
    }
}

fn clamp(k: &[u8; 32]) -> [u8; 32] {
    let mut c = *k;
    c[0] &= 248;
    c[31] &= 127;
    c[31] |= 64;
    c
}

/// RFC 7748 X25519 标量乘（Montgomery ladder，常数时间 cswap）
pub fn scalar_mult(k: &[u8; 32], u: &[u8; 32]) -> [u8; 32] {
    let k = clamp(k);
    let x1 = from_bytes(u);
    let (mut x2, mut z2) = (one(), zero());
    let (mut x3, mut z3) = (x1, one());
    let mut swap: u64 = 0;
    for t in (0..255).rev() {
        let kt = ((k[t / 8] >> (t % 8)) & 1) as u64;
        swap ^= kt;
        cswap(swap, &mut x2, &mut x3);
        cswap(swap, &mut z2, &mut z3);
        swap = kt;
        let a = add(x2, z2);
        let aa = sq(a);
        let b = sub(x2, z2);
        let bb = sq(b);
        let e = sub(aa, bb);
        let c = add(x3, z3);
        let d = sub(x3, z3);
        let da = mul(d, a);
        let cb = mul(c, b);
        x3 = sq(add(da, cb));
        z3 = mul(x1, sq(sub(da, cb)));
        x2 = mul(aa, bb);
        z2 = mul(e, add(aa, mul([A24, 0, 0, 0, 0], e)));
    }
    cswap(swap, &mut x2, &mut x3);
    cswap(swap, &mut z2, &mut z3);
    to_bytes(mul(x2, invert(z2)))
}

const BASE: [u8; 32] = [9, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                         0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0];

pub fn public_key(sk: &[u8; 32]) -> [u8; 32] { scalar_mult(sk, &BASE) }

pub fn unhex(s: &str) -> [u8; 32] {
    let v = crate::crypto::unhex(s);
    let mut o = [0u8; 32];
    let n = v.len().min(32);
    o[..n].copy_from_slice(&v[..n]);
    o
}

/// hex 输入输出的高层封装，供 JNI 直接调用
pub fn public_key_hex(sk_hex: &str) -> String { hex(&public_key(&unhex(sk_hex))) }
pub fn shared_hex(sk_hex: &str, peer_hex: &str) -> String {
    hex(&scalar_mult(&unhex(sk_hex), &unhex(peer_hex)))
}

#[cfg(test)]
mod tests {
    use super::*;
    fn h(pair: (&str, &str)) -> String { hex(&scalar_mult(&unhex(pair.0), &unhex(pair.1))) }
    #[test]
    fn rfc7748_scalar_mult_vectors() {
        assert_eq!(h(("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4",
                      "e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")),
                   "c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552");
        assert_eq!(h(("4b66e9d4d1b4673c5ad22691957d6af5c11b6421e0ea01d42ca4169e7918ba0d",
                      "e5210f12786811d3f4b7959d0538ae2c31dbe7106fc03c3efc4cd549c715a493")),
                   "95cbde9476e8907d7aade45cb4b873f88b595a68799fa152e6f8f7647aac7957");
    }
    #[test]
    fn rfc7748_alice_bob_agreement() {
        let a = "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a";
        let b = "5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb";
        assert_eq!(public_key_hex(a), "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a");
        assert_eq!(public_key_hex(b), "de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f");
        assert_eq!(shared_hex(a, &public_key_hex(b)),
                   "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742");
        assert_eq!(shared_hex(b, &public_key_hex(a)),
                   "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742");
    }
    #[test]
    fn extra_vectors() {
        assert_eq!(h(("f5ca3b96c7838c545526d696d35592778d63d5581f7c1b76495dadf8fa23e349",
                      "6f27fee5ebda5a2aa7a98042fb80c21d7b8bed490bccb9f56bd2a103bd896af8")),
                   "84ad211f10886d1ac1cebd1fe9153d0130af77ca8fdd3b89c53636f15ad82372");
        assert_eq!(h(("1b39ee625c7e2e8f73faed46dad0dd5fe9eb512d558b3427567d6c8fd3922e08",
                      "2c92a31bbca65a2ed4d82e0db200889508556c1538ddc8b91cec6eb57e5feb20")),
                   "68cfaeac2c9fff718f2314ecf87ad7651f3dfc1e8adf758e2410f740bd9cbf1f");
        assert_eq!(h(("55b01b0170f6c139932cf21f045c6cba65ef60e7bf31682fa0bd0f255c82f860",
                      "51ba2fae77638d673b5bfc2d42e91a5881553eb2482e06ed5fb98a542f395ca8")),
                   "39a3c6cf634b9e9d101d60495b5f147524805a8f44421ddd16bc1efc9343b469");
    }
    #[test]
    fn iterative_step_and_bad_inputs() {
        let k = "0900000000000000000000000000000000000000000000000000000000000000";
        assert_eq!(public_key_hex(k), "422c8e7a6227d7bca1350b3e2bb7279f7897b87bb6854b783c60e80311ae3079");
        // 非规范输入不 panic
        let _ = shared_hex("zz", "00");
    }
}
