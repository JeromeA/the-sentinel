/* Original pitch divisors, note stream and voice envelopes; Web Audio replaces PIT I/O. */
(function (S) {
    'use strict';
    const DIVISORS = [0x3550,0x348c,0x33cb,0x330d,0x3252,0x3199,0x30e3,0x3030,
        0x2f7f,0x2ed1,0x2e25,0x2d7b,0x2cd5,0x2c30,0x2b8e,0x2aee,
        0x2a50,0x29b5,0x291c,0x2885,0x27f0,0x275e,0x26cd,0x263f,
        0x25b3,0x2528,0x24a0,0x2419,0x2395,0x2312,0x2292,0x2213,
        0x2196,0x211a,0x20a1,0x2029,0x1fb3,0x1f3f,0x1ecc,0x1e5b,
        0x1dec,0x1d7e,0x1d12,0x1ca7,0x1c3e,0x1bd6,0x1b70,0x1b0b];
    const MELODY = [200,8,36,207,36,200,20,48,207,48,200,28,56,207,56,200,0,28,207,28,200,8,36,36,255,
        200,8,36,207,36,200,20,48,207,48,200,16,44,207,44,200,0,28,207,28,200,8,36,36,255,
        204,8,36,64,68,215,84,202,104,84,68,64,36,212,8,255,
        202,8,36,212,36,202,0,28,205,28,202,28,56,206,56,202,20,48,207,48,202,16,28,209,28,202,8,36,36,255];
    const EFFECTS = [
        [0x84,0,191,1,2,7,-2,7,0,0,255,1,0,0,0,0],
        [0x88,0,0,1,1,15,-2,7,0,16,1,1,0,0,0,0],
        [0x84,0,255,4,1,15,0,255,0,0,255,255,0,0,0,0],
        [0x80,0,34,1,15,1,-1,4,1,1,1,9,-1,1,0,8],
        [0x81,4,34,5,1,6,-1,6,6,2,1,5,-6,2,0,0],
        [0x82,0,144,1,15,1,-1,15,1,2,1,1,-1,1,0,7],
        [0x84,0,0,1,15,1,-15,1,0,0,255,1,0,0,0,0]
    ];
    // Keep the original 16-byte records as the reference, but decode them once
    // so playback operates on sound concepts rather than record offsets.
    function decodeEffect([
        control, level, pitch, envelopePeriod, envelopeStep, envelopeSteps,
        nextEnvelopeStep, nextEnvelopeSteps, firstPitchStep, firstPitchSteps,
        pitchPeriod, nextEnvelopePeriod, secondPitchStep, secondPitchSteps,
        thirdPitchStep, thirdPitchSteps
    ], channel, durationTicks) {
        const phases = [{step: firstPitchStep, steps: firstPitchSteps},
            {step: secondPitchStep, steps: secondPitchSteps}, {step: thirdPitchStep, steps: thirdPitchSteps}]
            .filter(phase => phase.steps > 0);
        return {
            channel, durationTicks,
            control: {voice: control & 3, noise: Boolean(control & 4), octaveReduction: (control >>> 3) & 7},
            level, pitch,
            envelope: {period: envelopePeriod, step: envelopeStep, steps: envelopeSteps,
                nextStep: nextEnvelopeStep, nextSteps: nextEnvelopeSteps, nextPeriod: nextEnvelopePeriod},
            pitchModulation: pitchPeriod < 128 && phases.length ? {period: pitchPeriod, phases} : null
        };
    }
    // Routing and the redraw-noise lifetime belong to each cue, rather than
    // being inferred from its position in the original effect table.
    const EFFECT = Object.freeze({
        SENTRY_ROTATION: decodeEffect(EFFECTS[0],3),
        MEANIE_ROTATION: decodeEffect(EFFECTS[1],3),
        ACTION_SUCCESS: decodeEffect(EFFECTS[2],3,16),
        MELODY_NOTE: decodeEffect(EFFECTS[3],0),
        WARNING_PULSE: decodeEffect(EFFECTS[4],1),
        ENERGY_FEEDBACK: decodeEffect(EFFECTS[5],2),
        TRANSITION_NOISE: decodeEffect(EFFECTS[6],3)
    });
    function decodeMelody(start) {
        const notes = [];
        let durationTicks = 0;
        for (let cursor = start; MELODY[cursor] !== 255; ++cursor) {
            const value = MELODY[cursor];
            if (value >= 200) durationTicks = (value - 200) * 4;
            else notes.push({pitch: value, durationTicks});
        }
        return notes;
    }
    const MELODIES = Object.freeze({
        INTRO: decodeMelody(0), TRANSFER: decodeMelody(25),
        LOSS: decodeMelody(50), VICTORY: decodeMelody(66)
    });
    function divisor(pitch, reduction = 0) {
        const octave = Math.floor(pitch / 48) - reduction;
        let value = DIVISORS[pitch % 48];
        if (Math.abs(octave) > 16) return 0;
        value = octave >= 0 ? value >>> octave : (value << -octave) & 65535;
        return value;
    }

    class Sound {
        constructor() {
            this.context = null; this.nodes = []; this.voices = [null, null, null, null];
            this.melodyNotes = null; this.nextNote = 0; this.noteCountdown = 0; this.muted = false;
            this.warning = false; this.warningCountdown = 0;
            this.paused = false;
            this.random = new S.World.Random(0x5678011234);
        }
        enable() {
            this.paused = false;
            if (!this.context) {
                const Audio = window.AudioContext || window.webkitAudioContext;
                if (!Audio) return Promise.resolve();
                this.context = new Audio();
                for (let i = 0; i < this.voices.length; ++i) {
                    const oscillator = this.context.createOscillator(), gain = this.context.createGain();
                    oscillator.type = 'square'; gain.gain.value = 0;
                    oscillator.connect(gain); gain.connect(this.context.destination); oscillator.start();
                    this.nodes.push({oscillator, gain});
                }
            }
            return this.context.resume().then(() => {
                if (this.paused) return this.context.suspend();
                this.updateOutput();
            }).catch(() => {});
        }
        pause() {
            this.paused = true; this.updateOutput();
            if (this.context) this.context.suspend().catch(() => {});
        }
        silence() {
            this.voices.fill(null); this.melodyNotes = null; this.warning = false; this.warningCountdown = 0; this.updateOutput();
        }
        setWarning(active) {
            if (active === this.warning) return;
            this.warning = active; this.voices[1] = null;
        }
        get melodyPlaying() { return this.melodyNotes !== null; }
        melody(notes) { this.melodyNotes = notes; this.nextNote = 0; this.noteCountdown = 0; }
        effect(definition, pitch) {
            if (!definition) return;
            const {channel, durationTicks, ...template} = definition;
            const effect = {...template, envelope: {...template.envelope}};
            if (pitch !== undefined) effect.pitch = pitch;
            const modulation = effect.pitchModulation;
            this.voices[channel] = {effect, envelopeCountdown: effect.envelope.period,
                pitchModulation: modulation ? {countdown: modulation.period, phase: 0, stepsLeft: modulation.phases[0].steps} : null,
                frequency: 100,
                ticksLeft: durationTicks};
        }
        tick(random = this.random) {
            // Autoplay approval/resume is asynchronous. Do not consume notes
            // while the context cannot play them (including after a pause).
            if (this.paused || (this.context && this.context.state !== 'running')) return;
            // Original dispatcher 008Bh: warning mode 4 triggers effect 4 at
            // 36h-tick intervals. Energy-drain feedback is separate (effect 5).
            if (this.warningCountdown) --this.warningCountdown;
            if (this.warning && !this.melodyPlaying && !this.warningCountdown) {
                this.effect(EFFECT.WARNING_PULSE); this.warningCountdown = 0x36;
            }
            if (this.noteCountdown) --this.noteCountdown;
            if (this.melodyPlaying && !this.noteCountdown) {
                const note = this.melodyNotes[this.nextNote];
                if (note) {
                    ++this.nextNote;
                    this.effect(EFFECT.MELODY_NOTE,note.pitch); this.noteCountdown = note.durationTicks;
                } else this.melodyNotes = null;
            }
            for (let slot = this.voices.length - 1; slot >= 0; --slot) {
                const voice = this.voices[slot];
                if (!voice) continue;
                // The redraw noise owns its timeout. Replacing it with another
                // effect or note must never leave a timer that silences that sound.
                if (voice.ticksLeft !== undefined && --voice.ticksLeft <= 0) {
                    this.voices[slot] = null; continue;
                }
                const effect = voice.effect, envelope = effect.envelope;
                let d = divisor(effect.pitch, effect.control.octaveReduction);
                if (effect.control.noise) d = (((~effect.pitch) & 255) << 8) | random.next();
                if (voice.envelopeCountdown >= 2) --voice.envelopeCountdown;
                else {
                    voice.envelopeCountdown = envelope.period;
                    if (!envelope.steps) {
                        if (envelope.step === envelope.nextStep) { this.voices[slot] = null; continue; }
                        envelope.step = envelope.nextStep; envelope.steps = envelope.nextSteps;
                        envelope.period = envelope.nextPeriod; voice.envelopeCountdown = envelope.nextPeriod;
                    }
                    --envelope.steps;
                    effect.level = Math.max(0, Math.min(effect.level + envelope.step, 15));
                }
                const modulation = voice.pitchModulation;
                if (modulation) {
                    const cycle = effect.pitchModulation;
                    if (modulation.countdown >= 2) --modulation.countdown;
                    else {
                        modulation.countdown = cycle.period;
                        if (!modulation.stepsLeft) {
                            modulation.phase = (modulation.phase + 1) % cycle.phases.length;
                            modulation.stepsLeft = cycle.phases[modulation.phase].steps;
                        }
                        --modulation.stepsLeft;
                        effect.pitch = (effect.pitch + cycle.phases[modulation.phase].step) & 255;
                        d = divisor(effect.pitch, effect.control.octaveReduction);
                    }
                }
                voice.frequency = d ? Math.min(18000, 1193182 / d) : 0;
            }
            this.updateOutput();
        }
        updateOutput() {
            if (!this.context) return;
            const now = this.context.currentTime;
            this.nodes.forEach((node, slot) => {
                if (this.paused) {
                    node.gain.gain.cancelScheduledValues(now);
                    node.gain.gain.setValueAtTime(0,now);
                    return;
                }
                const v = this.voices[slot], gain = !this.muted && v && v.frequency ? v.effect.level / 15 * 0.025 : 0;
                node.gain.gain.setTargetAtTime(gain, now, 0.003);
                if (v && v.frequency) node.oscillator.frequency.setTargetAtTime(v.frequency, now, 0.001);
            });
        }
    }
    S.Sound = Sound;
    S.SoundEffect = EFFECT;
    S.SoundMelody = MELODIES;
    S.SoundData = {DIVISORS, MELODY, EFFECTS, divisor};
}(window.Sentinel));
