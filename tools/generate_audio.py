#!/usr/bin/env python3
"""Generate the original Bankai soundtrack (app/src/main/res/raw/bankai.wav).

Standard library only. Timeline matches BankaiView:
  0.0 - 3.0   opening: darkness, low ambience, wind
  3.0 - 7.0   Act I   (soft drum hit at 3.0)
  7.0 - 10.5  Act II  (drum hit, tension starts building)
 10.5 - 14.0  Act III (drum hit, water movement)
 14.0 - 16.5  Final act (thread hum, rising tension, IMPACT at 15.8)
 16.5 - 19.5  final reveal, fading atmosphere
"""
import math
import os
import random
import struct
import wave

RATE = 22050
DURATION = 19.5
N = int(RATE * DURATION)
IMPACT = 15.8
ACTS = [3.0, 7.0, 10.5, 14.0]
TWO_PI = 2 * math.pi

random.seed(1729)
out = [0.0] * N


def env(t, a, b, fade_in, fade_out):
    """Trapezoid envelope active between a and b."""
    if t < a or t > b:
        return 0.0
    g = 1.0
    if fade_in > 0 and t < a + fade_in:
        g = (t - a) / fade_in
    if fade_out > 0 and t > b - fade_out:
        g = min(g, (b - t) / fade_out)
    return g


# 1. Low atmospheric drone with slowly building tension.
for i in range(N):
    t = i / RATE
    build = min(1.0, t / IMPACT)
    master = env(t, 0.0, DURATION, 2.5, 3.0)
    after = 0.45 if t > IMPACT else 1.0
    lfo = 0.75 + 0.25 * math.sin(TWO_PI * 0.15 * t)
    s = 0.30 * math.sin(TWO_PI * 55.0 * t)
    s += 0.18 * math.sin(TWO_PI * 82.4 * t + 0.5 * math.sin(TWO_PI * 0.3 * t))
    s += 0.10 * build * math.sin(TWO_PI * 110.7 * t)
    s += 0.06 * build * build * math.sin(TWO_PI * 164.8 * t)
    out[i] += s * lfo * master * after * 0.55

# 2. Wind: low-passed noise with a wandering cutoff.
lp = 0.0
lp2 = 0.0
for i in range(N):
    t = i / RATE
    gust = 0.5 + 0.5 * math.sin(TWO_PI * 0.11 * t) * math.sin(TWO_PI * 0.07 * t + 1.0)
    coef = 0.01 + 0.04 * gust
    lp += coef * (random.uniform(-1, 1) - lp)
    lp2 += coef * (lp - lp2)
    level = 0.9 * env(t, 0.0, DURATION, 3.0, 4.0) * (0.4 + 0.6 * gust)
    if t > IMPACT:
        level *= 0.6
    out[i] += lp2 * 6.0 * level

# 3. Soft taiko-like hits marking each act.
for start in ACTS:
    s0 = int(start * RATE)
    for j in range(int(1.6 * RATE)):
        i = s0 + j
        if i >= N:
            break
        tt = j / RATE
        freq = 70.0 * math.exp(-tt * 3.0) + 45.0
        out[i] += 0.55 * math.sin(TWO_PI * freq * tt) * math.exp(-tt * 3.5)

# 4. Water movement for Act III: brown noise swells plus small bubbles.
brown = 0.0
for i in range(int(10.0 * RATE), int(15.5 * RATE)):
    t = i / RATE
    brown = 0.995 * brown + 0.02 * random.uniform(-1, 1)
    swell = 0.5 + 0.5 * math.sin(TWO_PI * 0.6 * t)
    out[i] += brown * 2.2 * env(t, 10.0, 15.5, 1.0, 1.5) * (0.5 + 0.5 * swell)
for _ in range(28):
    start = random.uniform(10.6, 14.2)
    f0 = random.uniform(350, 900)
    s0 = int(start * RATE)
    for j in range(int(0.12 * RATE)):
        tt = j / RATE
        f = f0 * (1 + 6 * tt)
        out[s0 + j] += 0.06 * math.sin(TWO_PI * f * tt) * math.exp(-tt * 35)

# 5. Thin thread hum and rising tension leading into the cut.
phase = 0.0
for i in range(int(13.5 * RATE), int(IMPACT * RATE)):
    t = i / RATE
    p = (t - 13.5) / (IMPACT - 13.5)
    f = 220 * (1 + 1.2 * p * p)
    phase += TWO_PI * f / RATE
    out[i] += 0.12 * p * p * (math.sin(phase) + 0.4 * math.sin(2.01 * phase))
    out[i] += 0.05 * math.sin(TWO_PI * 1760 * t) * env(t, 14.0, IMPACT, 0.5, 0.05)

# 6. Dramatic final impact: deep boom, noise burst and a metallic "shing".
s0 = int(IMPACT * RATE)
for j in range(N - s0):
    tt = j / RATE
    i = s0 + j
    boom_f = 30 + 60 * math.exp(-tt * 6)
    boom = math.sin(TWO_PI * boom_f * tt) * math.exp(-tt * 1.6)
    burst = random.uniform(-1, 1) * math.exp(-tt * 14)
    shing = (math.sin(TWO_PI * 2637 * tt) + 0.7 * math.sin(TWO_PI * 3951 * tt)
             + 0.5 * math.sin(TWO_PI * 5274 * tt)) * math.exp(-tt * 2.5)
    out[i] += 1.1 * boom + 0.5 * burst + 0.10 * shing

# 7. Gentle low tail behind the final reveal.
for i in range(int(16.3 * RATE), N):
    t = i / RATE
    out[i] += 0.12 * math.sin(TWO_PI * 73.4 * t) * env(t, 16.3, DURATION, 1.0, 2.5)

# Global fade in/out and normalise.
for i in range(N):
    t = i / RATE
    out[i] *= min(1.0, t / 0.5) * min(1.0, (DURATION - t) / 1.2)
peak = max(abs(x) for x in out) or 1.0
scale = 0.9 / peak

path = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw", "bankai.wav")
with wave.open(path, "wb") as w:
    w.setnchannels(1)
    w.setsampwidth(2)
    w.setframerate(RATE)
    w.writeframes(b"".join(struct.pack("<h", int(max(-1.0, min(1.0, x * scale)) * 32767)) for x in out))
print("wrote", os.path.normpath(path), f"{DURATION}s")
