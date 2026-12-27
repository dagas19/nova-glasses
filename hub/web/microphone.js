"use strict";

const PIECE = 640;
const PIECE_MS = 40;
const HOLD_AFTER = 50; // 2 s
const TELL_QUIET_EVERY = 5; // 0.2 s
const KEEP_READY = 13; // 0.5 s
const LOUDER_THAN_NOISE = 2.5;
const FLOOR_RISE = 1.01;
const LOWEST_FLOOR = 0.0005;

/**
 * Cuts the sound into pieces of 40 ms, 16 bit, 16 kHz, one channel.
 * After 2 s without a voice it holds the pieces back, because the engine is paid for as long as sound comes.
 */
class Pieces extends AudioWorkletProcessor {
    constructor() {
        super();
        this.floor = null;
        this.quiet = 0;
        this.spoke = false;
        this.ready = [];
        this.start();
    }

    start() {
        this.pcm = new Int16Array(PIECE);
        this.filled = 0;
        this.power = 0;
    }

    process([[channel]]) {
        if (!channel) return true;
        for (let i = 0; i < channel.length; i++) {
            if (this.filled === 0) this.atMs = Math.round((currentFrame + i) * 1000 / sampleRate);
            const value = Math.max(-1, Math.min(1, channel[i]));
            this.power += value * value;
            this.pcm[this.filled++] = Math.round(value * 32767);
            if (this.filled === PIECE) {
                this.pass({ atMs: this.atMs, pcm: this.pcm }, this.isVoice(Math.sqrt(this.power / PIECE)));
                this.start();
            }
        }
        return true;
    }

    /** The noise floor falls at once and rises slowly, so the short gaps between words keep it low. */
    isVoice(loudness) {
        this.floor = Math.max(LOWEST_FLOOR, Math.min(loudness, (this.floor ?? loudness) * FLOOR_RISE));
        return loudness > this.floor * LOUDER_THAN_NOISE;
    }

    pass(piece, voice) {
        const held = this.quiet >= HOLD_AFTER;
        this.quiet = voice ? 0 : this.quiet + 1;
        const holds = this.quiet >= HOLD_AFTER;
        if (holds !== held) this.port.postMessage({ waiting: holds });

        this.ready.push(piece);
        if (!holds) {
            for (const { atMs, pcm } of this.ready) this.port.postMessage({ atMs, pcm }, [pcm.buffer]);
            this.ready = [];
        } else if (this.ready.length > KEEP_READY) {
            this.ready.shift();
        }

        this.spoke ||= voice;
        // The hub lets the engine finish its words in a pause. It is told again while the pause lasts.
        if (this.spoke && this.quiet > 0 && this.quiet <= HOLD_AFTER && this.quiet % TELL_QUIET_EVERY === 0) {
            const at = piece.atMs - (this.quiet - 1) * PIECE_MS;
            this.port.postMessage({ quiet: { at, ms: this.quiet * PIECE_MS } });
        }
    }
}

registerProcessor("pieces", Pieces);
