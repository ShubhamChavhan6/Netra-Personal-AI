/**
 * NETRA Dashboard — Client-side Logic
 * ─────────────────────────────────────
 * Handles:
 *   1. Health-check ping → marks agent as online / offline
 *   2. Chat send (text input + keyboard shortcuts)
 *   3. Push-to-Talk via Web Speech API (SpeechRecognition)
 *   4. Markdown rendering of assistant replies via marked.js
 *   5. Auto-resizing textarea
 *   6. Sidebar toggle (desktop collapse + mobile overlay)
 *   7. Welcome card dismiss on first message
 */

'use strict';

// ── Constants ──────────────────────────────────────────────────────────────
const API_BASE = '';   // same origin — Spring Boot serves static + API together
const CHAT_URL = `${API_BASE}/api/chat`;
const HEALTH_URL = `${API_BASE}/api/health`;

// ── DOM References ─────────────────────────────────────────────────────────
const messagesContainer = document.getElementById('messagesContainer');
const messageInput      = document.getElementById('messageInput');
const sendBtn           = document.getElementById('sendBtn');
const micBtn            = document.getElementById('micBtn');
const micLabel          = document.getElementById('micLabel');
const micIcon           = document.getElementById('micIcon');
const voiceStatus       = document.getElementById('voiceStatus');
const statusDot         = document.getElementById('statusDot');
const statusText        = document.getElementById('statusText');
const sidebarStatus     = document.getElementById('sidebarStatus');
const headerSubtitle    = document.getElementById('headerSubtitle');
const thinkingOverlay   = document.getElementById('thinkingOverlay');
const btnClear          = document.getElementById('btnClear');
const btnVoiceStop      = document.getElementById('btnVoiceStop');
const btnVoiceSleep     = document.getElementById('btnVoiceSleep');
const btnVoiceWake      = document.getElementById('btnVoiceWake');
const sidebar           = document.getElementById('sidebar');
const sidebarToggle     = document.getElementById('sidebarToggle');
const welcomeCard       = document.getElementById('welcomeCard');
const statusCapsule     = document.getElementById('statusCapsule');
const capsuleStateText  = document.getElementById('capsuleStateText');

// ── State ──────────────────────────────────────────────────────────────────
let isWaiting    = false;   // True while a request is in-flight
let isListening  = false;   // True while Web Speech API is recording
let recognition  = null;    // SpeechRecognition instance
let isSidebarOpen = true;

// ── Status Capsule Controller ──────────────────────────────────────────────
function setCapsuleState(state, label) {
    if (!statusCapsule) return;
    statusCapsule.className = 'floating-capsule';
    if (!state || state === 'idle' || state === 'STANDBY') {
        return;
    }
    const s = state.toLowerCase();
    statusCapsule.classList.add('active', s);
    if (capsuleStateText) {
        capsuleStateText.textContent = label || (s.charAt(0).toUpperCase() + s.slice(1) + '...');
    }
}

// ── marked.js configuration ────────────────────────────────────────────────
marked.setOptions({
    breaks: true,     // Convert \n to <br> inside paragraphs
    gfm: true,        // GitHub Flavored Markdown
    sanitize: false,  // Trust server output; we control the server
});

// ── Health Check ───────────────────────────────────────────────────────────
async function checkHealth() {
    try {
        const res = await fetch(HEALTH_URL, { signal: AbortSignal.timeout(5000) });
        if (res.ok) {
            const data = await res.json();
            setOnline(`${data.agent} v${data.version} · ready`);
        } else {
            setOffline('Backend returned ' + res.status);
        }
    } catch (err) {
        setOffline('Cannot reach backend');
    }
}

function setOnline(message) {
    statusDot.className = 'status-dot online';
    statusText.textContent = 'Online';
    sidebarStatus.classList.add('online');
    headerSubtitle.textContent = message;
    sendBtn.disabled = false;
}

function setOffline(reason) {
    statusDot.className = 'status-dot error';
    statusText.textContent = 'Offline';
    sidebarStatus.classList.remove('online');
    headerSubtitle.textContent = reason;
    sendBtn.disabled = true;
}

// ── Sidebar Toggle ─────────────────────────────────────────────────────────
sidebarToggle.addEventListener('click', () => {
    const isMobile = window.innerWidth <= 768;
    if (isMobile) {
        sidebar.classList.toggle('mobile-open');
    } else {
        isSidebarOpen = !isSidebarOpen;
        sidebar.classList.toggle('collapsed', !isSidebarOpen);
    }
});

// ── Clear Chat ─────────────────────────────────────────────────────────────
btnClear.addEventListener('click', async () => {
    // Remove all messages except the welcome card (re-insert it)
    messagesContainer.innerHTML = '';
    const newWelcome = welcomeCard.cloneNode(true);
    // Re-attach onclick handlers for chips — read from data-prompt attribute
    newWelcome.querySelectorAll('.prompt-chip').forEach(chip => {
        const prompt = chip.getAttribute('data-prompt') || chip.textContent.trim().replace(/^[^\w]+/, '').trim();
        chip.addEventListener('click', () => injectPrompt(prompt));
        chip.removeAttribute('onclick');
    });
    messagesContainer.appendChild(newWelcome);
    try {
        await fetch('/api/chat/clear', { method: 'POST' });
    } catch (ignored) {}
});

// ── Message Rendering ──────────────────────────────────────────────────────
function dismissWelcomeCard() {
    const card = messagesContainer.querySelector('.welcome-card');
    if (card) {
        card.style.transition = 'opacity 0.3s ease, transform 0.3s ease';
        card.style.opacity = '0';
        card.style.transform = 'translateY(-12px)';
        setTimeout(() => card.remove(), 300);
    }
}

function addMessage(role, text) {
    const isUser = role === 'user';
    const isError = role === 'error';

    const wrapper = document.createElement('div');
    wrapper.className = `message ${isError ? 'assistant error' : role}`;

    // Avatar
    const avatar = document.createElement('div');
    avatar.className = 'message-avatar';
    if (isUser) {
        avatar.textContent = 'Y';
    } else {
        const dot = document.createElement('div');
        dot.className = 'avatar-eye';
        avatar.appendChild(dot);
    }

    // Body
    const body = document.createElement('div');
    body.className = 'message-body';

    const sender = document.createElement('div');
    sender.className = 'message-sender';
    sender.textContent = isUser ? 'You' : 'NETRA';

    const content = document.createElement('div');
    content.className = 'message-content';

    if (isUser) {
        // Plain text for user messages (escape HTML)
        content.textContent = text;
    } else {
        // Parse markdown for assistant replies
        content.innerHTML = marked.parse(text);
    }

    const time = document.createElement('div');
    time.className = 'message-time';
    time.textContent = new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });

    body.appendChild(sender);
    body.appendChild(content);
    body.appendChild(time);
    wrapper.appendChild(avatar);
    wrapper.appendChild(body);

    messagesContainer.appendChild(wrapper);
    scrollToBottom();
    return wrapper;
}

function addTypingIndicator() {
    const wrapper = document.createElement('div');
    wrapper.className = 'message assistant';
    wrapper.id = 'typingIndicator';

    const avatar = document.createElement('div');
    avatar.className = 'message-avatar';
    const dot = document.createElement('div');
    dot.className = 'avatar-eye';
    avatar.appendChild(dot);

    const body = document.createElement('div');
    body.className = 'message-body';

    const content = document.createElement('div');
    content.className = 'message-content';

    const dots = document.createElement('div');
    dots.className = 'typing-indicator';
    dots.innerHTML = '<span></span><span></span><span></span>';
    content.appendChild(dots);
    body.appendChild(content);
    wrapper.appendChild(avatar);
    wrapper.appendChild(body);
    messagesContainer.appendChild(wrapper);
    scrollToBottom();
    return wrapper;
}

function removeTypingIndicator() {
    const indicator = document.getElementById('typingIndicator');
    if (indicator) indicator.remove();
}

function scrollToBottom() {
    messagesContainer.scrollTo({
        top: messagesContainer.scrollHeight,
        behavior: 'smooth'
    });
}

// ── Auto-resize Textarea ───────────────────────────────────────────────────
messageInput.addEventListener('input', () => {
    messageInput.style.height = 'auto';
    messageInput.style.height = Math.min(messageInput.scrollHeight, 160) + 'px';
});

// ── Keyboard Handling ──────────────────────────────────────────────────────
messageInput.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' && !e.shiftKey) {
        e.preventDefault();
        sendMessage();
    }
});

// ── Send Message ───────────────────────────────────────────────────────────
sendBtn.addEventListener('click', sendMessage);

async function sendMessage() {
    const text = messageInput.value.trim();
    if (!text || isWaiting) return;

    dismissWelcomeCard();

    messageInput.value = '';
    messageInput.style.height = 'auto';
    isWaiting = true;
    sendBtn.disabled = true;

    addMessage('user', text);
    const typingEl = addTypingIndicator();
    thinkingOverlay.classList.add('visible');
    setCapsuleState('thinking', 'Thinking...');

    try {
        const response = await fetch(CHAT_URL, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ message: text }),
        });

        removeTypingIndicator();

        if (!response.ok) {
            const errBody = await response.text();
            addMessage('error', `Server error ${response.status}: ${errBody}`);
            return;
        }

        const data = await response.json();

        if (data.status === 'error') {
            addMessage('error', data.reply);
        } else {
            addMessage('assistant', data.reply);
        }

    } catch (err) {
        removeTypingIndicator();
        addMessage('error',
            `**Network error:** Could not reach NETRA backend.\n\n` +
            `Make sure the Spring Boot server is running on port 8080.\n\n` +
            `_Details: ${err.message}_`
        );
    } finally {
        isWaiting = false;
        sendBtn.disabled = false;
        thinkingOverlay.classList.remove('visible');
        setCapsuleState('idle');
        messageInput.focus();
    }
}

// ── Push-to-Talk (Web Speech API) ─────────────────────────────────────────
const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;

if (!SpeechRecognition) {
    micBtn.title = 'Speech recognition not supported in this browser. Use Chrome or Edge.';
    micBtn.style.opacity = '0.4';
    micBtn.style.cursor = 'not-allowed';
} else {
    recognition = new SpeechRecognition();
    recognition.continuous = false;
    recognition.interimResults = true;
    recognition.lang = 'en-IN';  // Indian English — change as needed

    recognition.onstart = () => {
        isListening = true;
        micBtn.classList.add('listening');
        micLabel.textContent = '●';
        voiceStatus.className = 'voice-status';
        voiceStatus.textContent = '🎙 Listening…';
        setCapsuleState('listening', 'Listening...');
    };

    recognition.onresult = (event) => {
        let interim = '';
        let final = '';
        for (let i = event.resultIndex; i < event.results.length; i++) {
            const t = event.results[i][0].transcript;
            if (event.results[i].isFinal) {
                final += t;
            } else {
                interim += t;
            }
        }
        // Show interim text in the input box for visual feedback
        messageInput.value = final || interim;
        messageInput.style.height = 'auto';
        messageInput.style.height = Math.min(messageInput.scrollHeight, 160) + 'px';

        if (final) {
            voiceStatus.textContent = '✓ Transcribed — release to send';
        }
    };

    recognition.onerror = (event) => {
        voiceStatus.className = 'voice-status error';
        voiceStatus.textContent = `Voice error: ${event.error}`;
        setCapsuleState('idle');
        stopListening();
    };

    recognition.onend = () => {
        isListening = false;
        micBtn.classList.remove('listening');
        micLabel.textContent = 'Hold';

        // Auto-send if there's transcribed text and user released the button
        const text = messageInput.value.trim();
        if (text) {
            setTimeout(() => {
                voiceStatus.textContent = '';
                sendMessage();
            }, 300);
        } else {
            voiceStatus.textContent = '';
            setCapsuleState('idle');
        }
    };

    // Mouse events for desktop Push-to-Talk
    micBtn.addEventListener('mousedown', (e) => {
        e.preventDefault();
        startListening();
    });
    micBtn.addEventListener('mouseup', stopListening);
    micBtn.addEventListener('mouseleave', stopListening);

    // Touch events for mobile Push-to-Talk
    micBtn.addEventListener('touchstart', (e) => {
        e.preventDefault();
        startListening();
    }, { passive: false });
    micBtn.addEventListener('touchend', stopListening);
}

function startListening() {
    if (isListening || !recognition) return;
    try {
        messageInput.value = '';
        recognition.start();
    } catch (e) {
        voiceStatus.className = 'voice-status error';
        voiceStatus.textContent = 'Microphone access denied or unavailable.';
    }
}

function stopListening() {
    if (!isListening || !recognition) return;
    recognition.stop();
}

// ── Quick Prompt Injection (welcome card chips) ────────────────────────────
function injectPrompt(text) {
    messageInput.value = text;
    messageInput.style.height = 'auto';
    messageInput.style.height = Math.min(messageInput.scrollHeight, 160) + 'px';
    messageInput.focus();
    sendMessage();
}

// Expose globally for onclick handlers in HTML
window.injectPrompt = injectPrompt;

// ── Voice Status Backend Sync ──────────────────────────────────────────────
async function syncVoiceStatus() {
    try {
        const res = await fetch('/api/voice/status');
        if (res.ok) {
            const data = await res.json();
            if (data.state && !isWaiting && !isListening) {
                if (data.state === 'RECORDING' || data.state === 'FOLLOW_UP') {
                    setCapsuleState('listening', 'Listening...');
                } else if (data.state === 'PROCESSING') {
                    setCapsuleState('thinking', 'Thinking...');
                } else if (data.state === 'SPEAKING') {
                    setCapsuleState('speaking', 'Speaking...');
                } else if (data.state === 'SLEEPING') {
                    setCapsuleState('sleeping', 'Sleeping...');
                } else {
                    setCapsuleState('idle');
                }
            }
        }
    } catch (ignored) {}
}

// ── Voice Control Buttons ──────────────────────────────────────────────────
if (btnVoiceStop) {
    btnVoiceStop.addEventListener('click', async () => {
        try {
            await fetch('/api/voice/stop', { method: 'POST' });
            setCapsuleState('idle');
            voiceStatus.textContent = '🛑 Stopped';
            setTimeout(() => { voiceStatus.textContent = ''; }, 1500);
        } catch (e) { /* silently ignore if voice disabled */ }
    });
}

if (btnVoiceSleep) {
    btnVoiceSleep.addEventListener('click', async () => {
        try {
            await fetch('/api/voice/sleep', { method: 'POST' });
            setCapsuleState('sleeping', 'Sleeping...');
            voiceStatus.textContent = '😴 NETRA is sleeping';
            setTimeout(() => { voiceStatus.textContent = ''; }, 2000);
        } catch (e) { /* silently ignore if voice disabled */ }
    });
}

if (btnVoiceWake) {
    btnVoiceWake.addEventListener('click', async () => {
        try {
            await fetch('/api/voice/wake', { method: 'POST' });
            setCapsuleState('listening', 'Listening...');
            voiceStatus.textContent = '👁 NETRA is awake';
            setTimeout(() => { voiceStatus.textContent = ''; }, 2000);
        } catch (e) { /* silently ignore if voice disabled */ }
    });
}

// ── Boot Sequence ──────────────────────────────────────────────────────────
(async function boot() {
    sendBtn.disabled = true;
    headerSubtitle.textContent = 'Connecting to backend…';

    await checkHealth();

    // Re-ping every 30 seconds to detect if server goes down
    setInterval(checkHealth, 30_000);

    // Sync voice status with backend every 800ms
    setInterval(syncVoiceStatus, 800);

    messageInput.focus();
})();
