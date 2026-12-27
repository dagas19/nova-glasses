"""Makes the clips in this folder again: python make.py (needs numpy only).

All sound is computed: pulse trains and noise bursts through formant filters, no recording and no speech program.
Three people sit at -60, 0 and 60 degrees around a head that turns, in a room with echo and babble.
In "walk" two sit at -60 and 30, and the third walks from 0 to 55 while he talks, past the one at 30.
Four microphones hear them, at places that we assumed. Angles: 0 = ahead, + = right. Metres: x right, y forward, z up.
finder-py.json is not made here: it holds what our first finder, in Python, made of the same clips.
"""
import json
import os
import wave
import numpy as np

FS, C, NFFT = 16000, 343.0, 8192
HOP, WIN = 320, 1024
FREQ = np.arange(NFFT // 2 + 1) * FS / NFFT
ROOM = np.array([6.0, 5.0, 2.8])
HEAD = np.array([2.7, 2.3, 1.25])
MICS = np.array([[0.02, 0.095, -0.025], [0.078, -0.02, 0.0], [-0.07, 0.07, 0.0], [0.07, 0.07, 0.0]])
VOWELS = np.array([[730, 1090, 2440, 3400], [270, 2290, 3010, 3600], [530, 1840, 2480, 3500], [570, 840, 2410, 3300], [300, 870, 2240, 3200]])
# Pitch in Hz, from and to in seconds, side in degrees at the start and at the end.
SITTING = [(205, 0.5, 2.2, -60, -60), (115, 2.2, 3.9, 0, 0), (160, 3.9, 5.6, 60, 60)]
WALKING = [(205, 0.3, 1.3, -60, -60), (160, 1.4, 2.4, 30, 30), (115, 2.5, 7.4, 0, 55), (160, 7.5, 8.5, 30, 30)]


def convolve(x, ir):
    size = 1 << int(np.ceil(np.log2(len(x) + len(ir))))
    return np.fft.irfft(np.fft.rfft(x, size) * np.fft.rfft(ir, size), size)[:len(x)]


def formants(x, places):
    """Four resonances one after the other."""
    size = 2 * len(x)
    z = np.exp(-2j * np.pi * np.arange(size // 2 + 1) / size)
    h = np.ones(len(z), complex)
    for f, width in zip(places, (80, 100, 140, 200)):
        r = np.exp(-np.pi * width / FS)
        a, b = -2 * r * np.cos(2 * np.pi * f / FS), r * r
        h *= (1 + a + b) / (1 + a * z + b * z * z)
    return np.fft.irfft(np.fft.rfft(x, size) * h, size)[:len(x)]


def syllable(rng, pitch, n):
    burst = int(FS * rng.uniform(0.03, 0.07))
    out = np.zeros(n)
    hiss = np.diff(rng.standard_normal(burst + 1)) * np.hanning(burst)
    out[:burst] = 0.12 * hiss
    m = n - burst
    t = np.linspace(0, 1, m)
    hz = pitch * (1 + rng.uniform(-0.15, 0.15) + rng.uniform(-0.2, 0.2) * t)
    turns = np.floor(np.cumsum(hz) / FS)
    pulses = np.diff(turns, prepend=0.0) + 0.02 * rng.standard_normal(m)
    pulses = convolve(pulses, np.exp(-np.arange(200) / 8))
    pulses = np.diff(pulses, prepend=0.0)
    one, two = VOWELS[rng.choice(len(VOWELS), 2, replace=False)] * (1 + (pitch - 115) / 600)
    vowel = (1 - t) * formants(pulses, one) + t * formants(pulses, two)
    edge = np.minimum(1, np.minimum(t, 1 - t) * m / (0.03 * FS))
    out[burst:] += vowel / (vowel.std() + 1e-9) * edge * rng.uniform(0.6, 1.0)
    return out


def talk(rng, pitch, n):
    """3 to 5 syllables a second, with short gaps, and a longer one now and then."""
    out, at = np.zeros(n), 0
    while at < n:
        x = syllable(rng, pitch, int(FS / rng.uniform(3, 5)))
        e = min(n, at + len(x))
        out[at:e] = x[:e - at]
        at = e + int(FS * (rng.uniform(0.1, 0.2) if rng.random() < 0.15 else rng.uniform(0.0, 0.05)))
    return 0.1 * out


def unit(az, el=0.0):
    a, e = np.radians(az), np.radians(el)
    return np.stack([np.sin(a) * np.cos(e), np.cos(a) * np.cos(e), np.sin(e) * np.ones_like(a)], -1)


def transfer(mics, dirs, delays, gains):
    """How each microphone hears sounds from many directions: delay and shade of a round head (Brown and Duda)."""
    r = np.linalg.norm(mics, axis=1)
    th = np.arccos(np.clip(dirs @ (mics / r[:, None]).T, -1, 1))
    extra = np.where(th < np.pi / 2, -r * np.cos(th), r * (th - np.pi / 2)) / C
    alpha = 1.05 + 0.95 * np.cos(th / np.radians(150) * np.pi)
    w, w0 = 2 * np.pi * FREQ, 2 * C / 0.0875
    gains = gains if gains.ndim == 2 else gains[:, None]
    out = np.zeros((len(mics), len(FREQ)), complex)
    for m in range(len(mics)):
        shade = (1 + 1j * alpha[:, m][:, None] * w / w0) / (1 + 1j * w / w0)
        out[m] = np.sum(gains * shade * np.exp(-1j * w * (delays + extra[:, m] + 0.001)[:, None]), 0)
    return out


def echoes(src, t60, tmax=0.045):
    """The voice itself and its mirror images in the walls."""
    surface = 2 * (ROOM[0] * ROOM[1] + ROOM[0] * ROOM[2] + ROOM[1] * ROOM[2])
    beta = np.sqrt(1 - 0.161 * ROOM.prod() / (surface * t60))
    k = np.stack(np.meshgrid(*[np.arange(-4, 5)] * 3, indexing="ij"), -1).reshape(-1, 3)
    flips = [np.array(f) for f in np.ndindex(2, 2, 2)]
    rel = np.concatenate([(1 - 2 * f) * src + 2 * k * ROOM for f in flips]) - HEAD
    amp = np.concatenate([beta ** (np.abs(k - f).sum(1) + np.abs(k).sum(1)) for f in flips])
    d = np.linalg.norm(rel, axis=1)
    keep = d < tmax * C
    return rel[keep] / d[keep][:, None], d[keep] / C, amp[keep] / d[keep]


def tail(rng, t60, tmin=0.045, dirs=32):
    """The late echo, from all sides."""
    t = np.arange(NFFT) / FS
    level = np.sqrt(4 * np.pi * C / ROOM.prod() / FS / dirs * np.exp(-13.8 * t / t60)) * (t > tmin) * (t < 0.42)
    spec = np.fft.rfft(rng.standard_normal((dirs, NFFT)) * level, axis=1)
    return unit(rng.uniform(-180, 180, dirs), np.degrees(np.arcsin(rng.uniform(-1, 1, dirs)))), spec


def to_head(dirs, yaw):
    y = np.radians(yaw)
    return np.stack([dirs[:, 0] * np.cos(y) - dirs[:, 1] * np.sin(y), dirs[:, 0] * np.sin(y) + dirs[:, 1] * np.cos(y), dirs[:, 2]], 1)


def head_path(rng, n, most=35.0):
    """A new look direction about every 2 s."""
    yaw, at, now = np.zeros(n), 0, 0.0
    while at < n:
        hold = int(FS * rng.uniform(0.6, 2.2))
        yaw[at:at + hold] = now
        at += hold
        goal = rng.uniform(-most, most)
        move = int(FS * max(0.15, abs(goal - now) / 95))
        m = max(0, min(move, n - at))
        yaw[at:at + m] = (now + (goal - now) * (1 - np.cos(np.linspace(0, np.pi, move))) / 2)[:m]
        at += move
        now = goal
    return yaw


def moving(signal, h_of_yaw, yaw, step):
    """Filters for a few head angles, blended while the head turns."""
    out = np.zeros((len(MICS), len(signal)))
    for g in np.arange(np.floor(yaw.min() / step), np.ceil(yaw.max() / step) + 1) * step:
        weight = np.clip(1 - np.abs(yaw - g) / step, 0, 1)
        if weight.any():
            out += np.stack([convolve(signal, ir) for ir in np.fft.irfft(h_of_yaw(g), axis=1)]) * weight
    return out


def babble(rng, n):
    voices = sum(rng.uniform(0.6, 1) * talk(rng, rng.uniform(95, 230), n) for _ in range(7))
    hum = np.fft.irfft(np.fft.rfft(rng.standard_normal(n)) / np.sqrt(np.arange(n // 2 + 1) + 200), n)
    return voices / voices.std() + 0.5 * hum / hum.std()


def make(folder, name, seconds, snr, t60, turns=SITTING, voices=True, seed=1):
    """[snr] = voice over babble in dB."""
    n = int(seconds * FS) // HOP * HOP
    rng = np.random.default_rng(seed)
    mics = MICS + rng.normal(0, 0.002, MICS.shape)      # the finder does not know this 2 mm error
    yaw = head_path(rng, n)
    sound, dry = np.zeros((4, n)), []
    paths = []
    for pitch, start, end, first, last in turns:
        track = np.zeros(n)
        a, b = round(start * FS), round(end * FS)
        track[a:b] = talk(rng, pitch, b - a)[:len(track[a:b])]
        dry.append(track)
        paths.append(np.interp(np.arange(n), [a, b], [first, last]))
        late_dirs, late = tail(rng, t60)
        for side in np.arange(first, last + 3, 3) if voices else []:
            here = np.clip(1 - np.abs(paths[-1] - side) / 3, 0, 1)
            dirs, delays, gains = echoes(HEAD + 1.2 * unit(side), t60)
            sound += moving(track * here, lambda y: transfer(mics, to_head(dirs, y), delays, gains)
                            + transfer(mics, to_head(late_dirs, y), np.zeros(len(late_dirs)), late), yaw, 4.0)
    voice = np.mean(np.concatenate([d[np.abs(d) > 1e-3] for d in dry]) ** 2) / 1.2 ** 2
    noise = np.zeros((4, n))
    for _ in range(10):
        dirs = unit(rng.uniform(-180, 180), rng.uniform(-10, 40))[None]
        noise += moving(babble(rng, n), lambda y: transfer(mics, to_head(dirs, y), np.zeros(1), np.ones(1)), yaw, 8.0)
    noise *= np.sqrt(voice / 10 ** (snr / 10)) / noise.std()
    own = rng.normal(0, np.sqrt(voice) * 10 ** (-35 / 20), sound.shape)
    x = (sound + noise + own) * 10 ** (rng.normal(0, 1, (4, 1)) / 20)
    x = np.round(x / np.abs(x).max() * 16000).astype("<i2")

    with wave.open(os.path.join(folder, name + ".wav"), "wb") as w:
        w.setparams((4, 2, FS, 0, "NONE", ""))
        w.writeframes(x.T.tobytes())
    at = np.arange(WIN)[None] + HOP * np.arange((n - WIN) // HOP + 1)[:, None]
    level = np.stack([np.sqrt((d[at] ** 2).mean(1)) for d in dry])
    on = (level > 0.25 * np.median(level[level > 0.01])) & voices
    side = [round(float(paths[o.argmax()][t * HOP + WIN // 2]), 1) if o.sum() == 1 else None for t, o in enumerate(on.T)]
    truth = {"mics": MICS.tolist(), "yawEach10Ms": [round(float(y), 1) for y in yaw[::FS // 100]], "sideEach20Ms": side}
    with open(os.path.join(folder, name + ".json"), "w") as f:
        json.dump(truth, f)


if __name__ == "__main__":
    here = os.path.dirname(os.path.abspath(__file__))
    make(here, "quiet", 5.9, 20, 0.3)
    make(here, "cafe-10db", 5.9, 10, 0.5)
    make(here, "cafe-5db", 5.9, 5, 0.5)
    make(here, "noise-alone", 4.0, 0, 0.5, voices=False)
    make(here, "walk", 8.6, 10, 0.5, turns=WALKING)
