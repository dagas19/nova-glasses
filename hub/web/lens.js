"use strict";

const SAVED = "lens-saved";
const keys = {
    ArrowRight: "FORWARD", ArrowDown: "FORWARD", ArrowLeft: "BACK", ArrowUp: "BACK", Enter: "TAP", Escape: "DOUBLE_TAP",
};

const element = id => document.getElementById(id);
const canvas = element("lens");
const sampleButton = element("sample");
const microphoneButton = element("microphone");

let socket = null;
let picture = null;
let displayOn = true;
let brightness = 1;
let samplePlaying = false;
let microphoneMissing = null;
let microphoneAllowed = false;
let microphone = null;
let waitingForVoice = false;
let microphoneWork = Promise.resolve();

// The picture

function draw() {
    const { scene, widths } = picture;
    canvas.width = scene.width * devicePixelRatio;
    canvas.height = scene.height * devicePixelRatio;
    const pen = canvas.getContext("2d");
    pen.scale(devicePixelRatio, devicePixelRatio);
    pen.fillStyle = pen.strokeStyle = "#0f0";
    pen.lineCap = pen.lineJoin = "round";
    for (const stroke of scene.strokes) {
        pen.globalAlpha = stroke.light;
        pen.lineWidth = stroke.width;
        pen.beginPath();
        for (const point of stroke.points) pen.lineTo(point.x, point.y);
        pen.stroke();
    }
    scene.texts.forEach((text, i) => {
        pen.globalAlpha = text.light;
        pen.font = `${text.size}px Lens, sans-serif`;
        const natural = pen.measureText(text.text).width;
        if (natural === 0) return;
        // The hub measured the row and broke it there. This browser's letters are stretched to end at the same place.
        pen.save();
        pen.translate(text.x, text.y);
        pen.scale(widths[i] / natural, 1);
        pen.fillText(text.text, 0, 0);
        pen.restore();
    });
}

function showDisplay() {
    // Half the light is easy to read on a clear lens at night, but not on a computer's screen.
    canvas.style.opacity = displayOn ? 0.6 + 0.4 * brightness : 0;
    element("state").textContent = displayOn ? "The lens is on." : "The lens is off. Press Enter to wake it.";
}

// The line to the hub

function tell(message) {
    if (socket?.readyState === WebSocket.OPEN) socket.send(JSON.stringify(message));
}

const onMessage = {
    about(m) {
        microphoneMissing = m.microphoneMissing;
        displayOn = true;
        brightness = 1;
        showDisplay();
        setButtons(true);
    },
    picture(m) {
        picture = m;
        draw();
    },
    display(m) {
        displayOn = m.on;
        showDisplay();
    },
    brightness(m) {
        brightness = m.level;
        showDisplay();
    },
    save(m) {
        localStorage.setItem(SAVED, JSON.stringify({ ...saved(), [m.name]: m.value }));
    },
    microphone(m) {
        if (m.open && !microphoneAllowed) {
            tell({ t: "microphone", open: false, trouble: "Click the microphone button on the page first." });
        } else {
            setMicrophone(m.open);
        }
    },
    sample(m) {
        samplePlaying = m.playing;
        showButtons();
    },
    replaced() {
        socket.onclose = null;
        stop("This lens is open in a newer tab.");
    },
};

function saved() {
    return JSON.parse(localStorage.getItem(SAVED) ?? "{}");
}

function connect() {
    socket = new WebSocket(`ws://${location.host}/lens`);
    socket.binaryType = "arraybuffer";
    socket.onopen = () => {
        const id = sessionStorage.getItem("lens-id") ?? crypto.randomUUID();
        sessionStorage.setItem("lens-id", id);
        tell({ t: "start", id, saved: saved() });
    };
    socket.onmessage = event => {
        const message = JSON.parse(event.data);
        onMessage[message.t](message);
    };
    socket.onclose = () => {
        stop("The hub is not running. Start it again, this page connects by itself.");
        setTimeout(connect, 1000);
    };
}

function stop(why) {
    setMicrophone(false);
    samplePlaying = false;
    canvas.style.opacity = 0;
    element("state").textContent = why;
    setButtons(false);
}

// The microphone

/** One change after the other: a microphone that still opens can not be closed yet. */
function setMicrophone(open) {
    microphoneWork = microphoneWork.then(() => (open ? openMicrophone() : closeMicrophone()));
    return microphoneWork;
}

async function openMicrophone() {
    if (microphone) return;
    const opening = {};
    let trouble = null;
    element("microphone-state").textContent = "Your browser may ask if this page can use the microphone. Allow it.";
    try {
        opening.stream = await navigator.mediaDevices.getUserMedia({
            audio: { channelCount: 1, echoCancellation: false, noiseSuppression: false, autoGainControl: false },
        });
        opening.context = new AudioContext({ sampleRate: 16000 });
        await opening.context.audioWorklet.addModule("microphone.js");
        const pieces = new AudioWorkletNode(opening.context, "pieces", { numberOfOutputs: 0, channelCount: 1, channelCountMode: "explicit" });
        let number = 0;
        waitingForVoice = false;
        pieces.port.onmessage = ({ data }) => {
            if (data.pcm) return sendSound(number++, data);
            if (data.quiet) return tell({ t: "quiet", ...data.quiet });
            waitingForVoice = data.waiting;
            showButtons();
        };
        opening.context.createMediaStreamSource(opening.stream).connect(pieces);
        opening.stream.getAudioTracks()[0].onended = () => {
            element("microphone-state").dataset.trouble = "The microphone is gone.";
            setMicrophone(false);
        };
        microphone = opening;
    } catch (error) {
        release(opening);
        trouble = microphoneTrouble(error);
    }
    element("microphone-state").dataset.trouble = trouble ?? "";
    showButtons();
    tell({ t: "microphone", open: microphone !== null, trouble });
}

function closeMicrophone() {
    if (!microphone) return;
    release(microphone);
    microphone = null;
    showButtons();
    tell({ t: "microphone", open: false });
}

function release({ stream, context }) {
    stream?.getTracks().forEach(track => track.stop());
    context?.close();
}

function microphoneTrouble(error) {
    if (error.name === "NotAllowedError") return "The browser may not use the microphone. Allow it next to the page's address.";
    if (error.name === "NotFoundError") return "This computer has no microphone.";
    return "The microphone does not work in this browser. Try Chrome.";
}

/** Kind 1 = sound, then the number, the time and the samples: the same bytes as on the line from the glasses. */
function sendSound(number, { atMs, pcm }) {
    if (!microphone || socket.readyState !== WebSocket.OPEN) return;
    const bytes = new ArrayBuffer(14 + pcm.length * 2);
    const view = new DataView(bytes);
    view.setUint8(0, 1);
    view.setUint32(2, number);
    view.setBigInt64(6, BigInt(atMs));
    pcm.forEach((sample, i) => view.setInt16(14 + i * 2, sample, true));
    socket.send(bytes);
}

// Buttons and keys

function setButtons(connected) {
    for (const button of document.querySelectorAll("button")) button.disabled = !connected;
    if (microphoneMissing) microphoneButton.disabled = true;
    showButtons();
}

function showButtons() {
    sampleButton.textContent = samplePlaying ? "Stop the sample talk" : "Play a sample talk";
    sampleButton.classList.toggle("on", samplePlaying);

    const state = element("microphone-state");
    const on = microphone !== null;
    microphoneButton.textContent = on ? "Turn the microphone off" : "Use this computer's microphone";
    microphoneButton.classList.toggle("on", on);
    state.classList.toggle("on", on);
    state.textContent = on
        ? `The microphone is ON. ${waitingForVoice ? "Waiting for a voice." : "The lens shows what it hears."}`
        : microphoneMissing || state.dataset.trouble || "The microphone is off.";
}

sampleButton.onclick = async () => {
    const play = !samplePlaying;
    if (play) await setMicrophone(false);
    tell({ t: "sample", play });
};

microphoneButton.onclick = () => {
    microphoneAllowed = true;
    setMicrophone(microphone === null);
};

for (const button of document.querySelectorAll("[data-move]")) {
    button.onclick = () => tell({ t: "move", move: button.dataset.move });
}

// After a click with the mouse the keys belong to the lens again.
document.addEventListener("pointerup", () => setTimeout(() => document.activeElement?.blur()));

document.addEventListener("keydown", event => {
    const move = keys[event.key];
    const pressesButton = event.key === "Enter" && event.target instanceof HTMLButtonElement;
    if (!move || pressesButton || event.repeat || event.ctrlKey || event.metaKey || event.altKey) return;
    event.preventDefault();
    tell({ t: "move", move });
});

// A canvas does not wait for a font by itself.
document.fonts.load("20px Lens").finally(connect);
