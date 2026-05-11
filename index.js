import {
    extension_settings
} from "../../../extensions.js";

import {
    eventSource,
    event_types,
    saveSettingsDebounced
} from "../../../../script.js";

const EXT_ID = "pet";
const extensionFolderPath = `scripts/extensions/third-party/${EXT_ID}`;

const BUILT_IN_PETS = [
    { id: "cat", name: "猫咪", emoji: "🐱", type: "emoji" },
    { id: "dog", name: "小狗", emoji: "🐶", type: "emoji" },
    { id: "bunny", name: "兔子", emoji: "🐰", type: "emoji" },
    { id: "fox", name: "狐狸", emoji: "🦊", type: "emoji" },
    { id: "panda", name: "熊猫", emoji: "🐼", type: "emoji" },
    { id: "hamster", name: "仓鼠", emoji: "🐹", type: "emoji" },
    { id: "penguin", name: "企鹅", emoji: "🐧", type: "emoji" },
    { id: "dragon", name: "小龙", emoji: "🐉", type: "emoji" },
    { id: "ghost", name: "幽灵", emoji: "👻", type: "emoji" },
    { id: "slime", name: "史莱姆", emoji: "🟢", type: "emoji" },
];

const defaultSettings = {
    enabled: true,
    currentPetId: "cat",
    customPets: [],
    petSize: 64,
    animationSpeed: 1.0,
    idleAnimation: true,
    reactToChat: true,
    position: { x: 20, y: 80 },
    showOnMobile: true,
    petName: "",
    speechBubbleEnabled: true,
    speechBubbleDuration: 4000,
    androidAppEnabled: false,
    androidAppPort: 8765,
};

let petContainer = null;
let petElement = null;
let speechBubble = null;
let isDragging = false;
let dragOffset = { x: 0, y: 0 };
let currentReactionTimeout = null;
let androidWs = null;
let androidWsServer = null;
let lastEventId = 0;
const eventQueue = [];

function getSettings() {
    if (!extension_settings[EXT_ID]) {
        extension_settings[EXT_ID] = JSON.parse(JSON.stringify(defaultSettings));
        saveSettingsDebounced();
    }
    return extension_settings[EXT_ID];
}

function waitForElement(selector, timeout = 10000) {
    return new Promise((resolve, reject) => {
        const el = document.querySelector(selector);
        if (el) return resolve(el);
        const start = Date.now();
        const interval = setInterval(() => {
            const el = document.querySelector(selector);
            if (el) { clearInterval(interval); resolve(el); }
            else if (Date.now() - start > timeout) { clearInterval(interval); reject(new Error(`等待元素 ${selector} 超时`)); }
        }, 100);
    });
}

function getCurrentPetData() {
    const settings = getSettings();
    const builtIn = BUILT_IN_PETS.find(p => p.id === settings.currentPetId);
    if (builtIn) return builtIn;
    const custom = settings.customPets.find(p => p.id === settings.currentPetId);
    if (custom) return custom;
    return BUILT_IN_PETS[0];
}

function getPetStateForAndroid() {
    const settings = getSettings();
    const petData = getCurrentPetData();
    return {
        pet: petData,
        size: settings.petSize,
        animationSpeed: settings.animationSpeed,
        idleAnimation: settings.idleAnimation,
        petName: settings.petName,
        speechBubbleEnabled: settings.speechBubbleEnabled,
        speechBubbleDuration: settings.speechBubbleDuration,
        position: settings.position,
        enabled: settings.enabled,
    };
}

function sendToAndroidApp(data) {
    if (androidWs && androidWs.readyState === WebSocket.OPEN) {
        androidWs.send(JSON.stringify(data));
    }
}

function broadcastEvent(type, payload) {
    lastEventId++;
    const event = { id: lastEventId, type, payload, timestamp: Date.now() };
    eventQueue.push(event);
    if (eventQueue.length > 50) eventQueue.shift();
    sendToAndroidApp(event);
}

function startAndroidBridge() {
    const settings = getSettings();
    if (!settings.androidAppEnabled) return;

    try {
        if (androidWsServer) {
            androidWsServer.close();
            androidWsServer = null;
        }

        const port = settings.androidAppPort || 8765;
        const wsUrl = `ws://127.0.0.1:${port}`;

        androidWs = new WebSocket(wsUrl);

        androidWs.onopen = () => {
            console.log("[Pet] 已连接到安卓桌宠应用");
            sendToAndroidApp({ type: "init", payload: getPetStateForAndroid() });
            const statusEl = document.getElementById("pet-android-status");
            if (statusEl) statusEl.textContent = "已连接";
            const statusDot = document.getElementById("pet-android-status-dot");
            if (statusDot) statusDot.classList.add("pet-status-connected");
        };

        androidWs.onmessage = (event) => {
            try {
                const data = JSON.parse(event.data);
                handleAndroidMessage(data);
            } catch (e) {
                console.warn("[Pet] 收到无效消息:", e);
            }
        };

        androidWs.onclose = () => {
            console.log("[Pet] 与安卓桌宠应用断开连接");
            const statusEl = document.getElementById("pet-android-status");
            if (statusEl) statusEl.textContent = "未连接";
            const statusDot = document.getElementById("pet-android-status-dot");
            if (statusDot) statusDot.classList.remove("pet-status-connected");

            if (getSettings().androidAppEnabled) {
                setTimeout(() => startAndroidBridge(), 3000);
            }
        };

        androidWs.onerror = () => {
            const statusEl = document.getElementById("pet-android-status");
            if (statusEl) statusEl.textContent = "连接失败，重试中...";
        };
    } catch (err) {
        console.error("[Pet] 安卓桥接启动失败:", err);
    }
}

function stopAndroidBridge() {
    if (androidWs) {
        androidWs.close();
        androidWs = null;
    }
}

function handleAndroidMessage(data) {
    switch (data.type) {
        case "get_state":
            sendToAndroidApp({ type: "state", payload: getPetStateForAndroid() });
            break;
        case "update_position":
            const settings = getSettings();
            if (data.payload) {
                settings.position = data.payload;
                saveSettingsDebounced();
            }
            break;
        case "pet_clicked":
            triggerReaction("bounce");
            showSpeechBubble(getRandomPetPhrase());
            break;
        case "pet_double_clicked":
            triggerReaction("spin");
            showSpeechBubble("好晕！💫");
            break;
    }
}

function createPetContainer() {
    if (petContainer) petContainer.remove();

    petContainer = document.createElement("div");
    petContainer.id = "pet-container";
    petContainer.classList.add("pet-container");

    petElement = document.createElement("div");
    petElement.id = "pet-character";
    petElement.classList.add("pet-character");

    speechBubble = document.createElement("div");
    speechBubble.id = "pet-speech-bubble";
    speechBubble.classList.add("pet-speech-bubble", "pet-speech-hidden");

    updatePetAppearance();
    updatePetPosition();

    petContainer.appendChild(speechBubble);
    petContainer.appendChild(petElement);
    document.body.appendChild(petContainer);

    setupDragging();
    setupPetClick();
}

function updatePetAppearance() {
    if (!petElement) return;
    const settings = getSettings();
    const petData = getCurrentPetData();

    petElement.style.width = settings.petSize + "px";
    petElement.style.height = settings.petSize + "px";

    if (petData.type === "emoji") {
        petElement.innerHTML = "";
        petElement.style.backgroundImage = "";
        petElement.textContent = petData.emoji;
        petElement.style.fontSize = (settings.petSize * 0.8) + "px";
        petElement.style.display = "flex";
        petElement.style.alignItems = "center";
        petElement.style.justifyContent = "center";
        petElement.style.lineHeight = "1";
    } else if (petData.type === "image") {
        petElement.textContent = "";
        petElement.style.fontSize = "";
        petElement.style.backgroundImage = `url(${petData.imageUrl})`;
        petElement.style.backgroundSize = "contain";
        petElement.style.backgroundRepeat = "no-repeat";
        petElement.style.backgroundPosition = "center";
    }

    if (settings.idleAnimation && settings.enabled) {
        petElement.classList.add("pet-idle-animate");
    } else {
        petElement.classList.remove("pet-idle-animate");
    }

    broadcastEvent("pet_updated", getPetStateForAndroid());
}

function updatePetPosition() {
    if (!petContainer) return;
    const settings = getSettings();
    const vw = window.innerWidth;
    const vh = window.innerHeight;
    const x = Math.min(settings.position.x, vw - settings.petSize);
    const y = Math.min(settings.position.y, vh - settings.petSize);
    petContainer.style.left = x + "px";
    petContainer.style.top = y + "px";
}

function setupDragging() {
    if (!petContainer) return;

    function onStart(e) {
        if (!getSettings().enabled) return;
        isDragging = true;
        petContainer.classList.add("pet-dragging");
        const rect = petContainer.getBoundingClientRect();
        const clientX = e.touches ? e.touches[0].clientX : e.clientX;
        const clientY = e.touches ? e.touches[0].clientY : e.clientY;
        dragOffset.x = clientX - rect.left;
        dragOffset.y = clientY - rect.top;
        e.preventDefault();
    }

    function onMove(e) {
        if (!isDragging) return;
        const clientX = e.touches ? e.touches[0].clientX : e.clientX;
        const clientY = e.touches ? e.touches[0].clientY : e.clientY;
        let newX = clientX - dragOffset.x;
        let newY = clientY - dragOffset.y;
        const size = getSettings().petSize;
        newX = Math.max(0, Math.min(newX, window.innerWidth - size));
        newY = Math.max(0, Math.min(newY, window.innerHeight - size));
        petContainer.style.left = newX + "px";
        petContainer.style.top = newY + "px";
        e.preventDefault();
    }

    function onEnd() {
        if (!isDragging) return;
        isDragging = false;
        petContainer.classList.remove("pet-dragging");
        const rect = petContainer.getBoundingClientRect();
        const settings = getSettings();
        settings.position.x = rect.left;
        settings.position.y = rect.top;
        saveSettingsDebounced();
    }

    petContainer.addEventListener("mousedown", onStart);
    document.addEventListener("mousemove", onMove);
    document.addEventListener("mouseup", onEnd);
    petContainer.addEventListener("touchstart", onStart, { passive: false });
    document.addEventListener("touchmove", onMove, { passive: false });
    document.addEventListener("touchend", onEnd);
}

function setupPetClick() {
    if (!petElement) return;
    let clickTimer = null;
    petElement.addEventListener("click", (e) => {
        if (isDragging) return;
        if (clickTimer) {
            clearTimeout(clickTimer);
            clickTimer = null;
            return;
        }
        clickTimer = setTimeout(() => {
            clickTimer = null;
            triggerReaction("bounce");
            showSpeechBubble(getRandomPetPhrase());
        }, 250);
    });
    petElement.addEventListener("dblclick", () => {
        if (clickTimer) {
            clearTimeout(clickTimer);
            clickTimer = null;
        }
        triggerReaction("spin");
        showSpeechBubble("好晕！💫");
    });
}

const PET_PHRASES = [
    "喵~", "今天天气不错呢~", "摸摸我~", "好困...", "有什么好玩的吗？",
    "嘻嘻~", "我在看着你哦~", "饿了...", "陪我玩~", "好无聊啊~",
    "你今天开心吗？", "嘿嘿~", "想睡觉了...", "你好呀~", "我最可爱了！",
    "嗯哼~", "不要走嘛~", "好温暖~", "再摸摸~", "我在这儿呢~",
];

function getRandomPetPhrase() {
    return PET_PHRASES[Math.floor(Math.random() * PET_PHRASES.length)];
}

function showSpeechBubble(text) {
    const settings = getSettings();
    if (!settings.speechBubbleEnabled || !speechBubble) return;
    if (currentReactionTimeout) clearTimeout(currentReactionTimeout);
    speechBubble.textContent = text;
    speechBubble.classList.remove("pet-speech-hidden");
    speechBubble.classList.add("pet-speech-visible");
    currentReactionTimeout = setTimeout(() => {
        speechBubble.classList.remove("pet-speech-visible");
        speechBubble.classList.add("pet-speech-hidden");
    }, settings.speechBubbleDuration);
}

function triggerReaction(type) {
    if (!petElement) return;
    petElement.classList.remove("pet-reaction-bounce", "pet-reaction-spin", "pet-reaction-shake", "pet-reaction-jump");
    void petElement.offsetWidth;
    switch (type) {
        case "bounce": petElement.classList.add("pet-reaction-bounce"); break;
        case "spin": petElement.classList.add("pet-reaction-spin"); break;
        case "shake": petElement.classList.add("pet-reaction-shake"); break;
        case "jump": petElement.classList.add("pet-reaction-jump"); break;
    }
    setTimeout(() => {
        petElement.classList.remove("pet-reaction-bounce", "pet-reaction-spin", "pet-reaction-shake", "pet-reaction-jump");
    }, 800);
}

function showPet() {
    if (petContainer) petContainer.style.display = "block";
}

function hidePet() {
    if (petContainer) petContainer.style.display = "none";
}

function onChatMessage() {
    const settings = getSettings();
    if (!settings.enabled || !settings.reactToChat) return;
    triggerReaction("bounce");
    const chatPhrases = [
        "新消息！", "有人说话了~", "听到了听到了~", "好热闹！", "来消息啦~",
    ];
    const phrase = chatPhrases[Math.floor(Math.random() * chatPhrases.length)];
    showSpeechBubble(phrase);
    broadcastEvent("chat_message", { phrase });
}

async function handlePetImageUpload(file) {
    return new Promise((resolve, reject) => {
        if (!file.type.startsWith("image/")) {
            reject(new Error("请选择图片文件"));
            return;
        }
        if (file.size > 2 * 1024 * 1024) {
            reject(new Error("图片大小不能超过2MB"));
            return;
        }
        const reader = new FileReader();
        reader.onload = (e) => {
            const img = new Image();
            img.onload = () => {
                resolve({
                    id: "custom_" + Date.now(),
                    name: file.name.replace(/\.[^.]+$/, ""),
                    type: "image",
                    imageUrl: e.target.result,
                });
            };
            img.onerror = () => reject(new Error("图片加载失败"));
            img.src = e.target.result;
        };
        reader.onerror = () => reject(new Error("文件读取失败"));
        reader.readAsDataURL(file);
    });
}

function renderPetList() {
    const listEl = document.getElementById("pet-list-container");
    if (!listEl) return;
    const settings = getSettings();
    listEl.innerHTML = "";

    BUILT_IN_PETS.forEach(pet => {
        const item = createPetListItem(pet, pet.id === settings.currentPetId, false);
        listEl.appendChild(item);
    });

    settings.customPets.forEach(pet => {
        const item = createPetListItem(pet, pet.id === settings.currentPetId, true);
        listEl.appendChild(item);
    });
}

function createPetListItem(pet, isActive, isCustom) {
    const item = document.createElement("div");
    item.classList.add("pet-list-item");
    if (isActive) item.classList.add("pet-list-item-active");

    const preview = document.createElement("div");
    preview.classList.add("pet-list-item-preview");
    if (pet.type === "emoji") {
        preview.textContent = pet.emoji;
        preview.style.fontSize = "28px";
        preview.style.display = "flex";
        preview.style.alignItems = "center";
        preview.style.justifyContent = "center";
    } else if (pet.type === "image") {
        preview.style.backgroundImage = `url(${pet.imageUrl})`;
        preview.style.backgroundSize = "contain";
        preview.style.backgroundRepeat = "no-repeat";
        preview.style.backgroundPosition = "center";
    }

    const info = document.createElement("div");
    info.classList.add("pet-list-item-info");

    const name = document.createElement("span");
    name.classList.add("pet-list-item-name");
    name.textContent = pet.name;

    const tag = document.createElement("span");
    tag.classList.add("pet-list-item-tag");
    tag.textContent = isCustom ? "自定义" : "内置";

    info.appendChild(name);
    info.appendChild(tag);

    const actions = document.createElement("div");
    actions.classList.add("pet-list-item-actions");

    const selectBtn = document.createElement("button");
    selectBtn.classList.add("menu_button", "interactable");
    selectBtn.innerHTML = isActive ? '<i class="fa-solid fa-check"></i>' : '<i class="fa-solid fa-hand-pointer"></i>';
    selectBtn.title = isActive ? "当前使用中" : "选择此桌宠";
    if (!isActive) {
        selectBtn.addEventListener("click", () => {
            const settings = getSettings();
            settings.currentPetId = pet.id;
            saveSettingsDebounced();
            updatePetAppearance();
            renderPetList();
            triggerReaction("bounce");
            showSpeechBubble("换新衣服啦~✨");
        });
    }

    actions.appendChild(selectBtn);

    if (isCustom) {
        const deleteBtn = document.createElement("button");
        deleteBtn.classList.add("menu_button", "interactable");
        deleteBtn.innerHTML = '<i class="fa-solid fa-trash"></i>';
        deleteBtn.title = "删除此桌宠";
        deleteBtn.addEventListener("click", () => {
            const settings = getSettings();
            settings.customPets = settings.customPets.filter(p => p.id !== pet.id);
            if (settings.currentPetId === pet.id) {
                settings.currentPetId = BUILT_IN_PETS[0].id;
                updatePetAppearance();
            }
            saveSettingsDebounced();
            renderPetList();
            toastr.success("桌宠已删除");
        });
        actions.appendChild(deleteBtn);
    }

    item.appendChild(preview);
    item.appendChild(info);
    item.appendChild(actions);

    return item;
}

function bindSettingsEvents() {
    const enabledCb = document.getElementById("pet-enabled-checkbox");
    if (enabledCb) {
        const settings = getSettings();
        enabledCb.checked = settings.enabled;
        enabledCb.addEventListener("change", () => {
            settings.enabled = enabledCb.checked;
            saveSettingsDebounced();
            if (settings.enabled) {
                createPetContainer();
                showPet();
            } else {
                hidePet();
            }
        });
    }

    const sizeSlider = document.getElementById("pet-size-slider");
    const sizeValue = document.getElementById("pet-size-value");
    if (sizeSlider) {
        const settings = getSettings();
        sizeSlider.value = settings.petSize;
        if (sizeValue) sizeValue.textContent = settings.petSize + "px";
        sizeSlider.addEventListener("input", () => {
            const val = parseInt(sizeSlider.value);
            if (sizeValue) sizeValue.textContent = val + "px";
            const settings = getSettings();
            settings.petSize = val;
            saveSettingsDebounced();
            updatePetAppearance();
            updatePetPosition();
        });
    }

    const speedSlider = document.getElementById("pet-speed-slider");
    const speedValue = document.getElementById("pet-speed-value");
    if (speedSlider) {
        const settings = getSettings();
        speedSlider.value = settings.animationSpeed;
        if (speedValue) speedValue.textContent = settings.animationSpeed.toFixed(1) + "x";
        speedSlider.addEventListener("input", () => {
            const val = parseFloat(speedSlider.value);
            if (speedValue) speedValue.textContent = val.toFixed(1) + "x";
            const settings = getSettings();
            settings.animationSpeed = val;
            saveSettingsDebounced();
            if (petElement) {
                petElement.style.animationDuration = (2 / val) + "s";
            }
        });
    }

    const idleCb = document.getElementById("pet-idle-checkbox");
    if (idleCb) {
        const settings = getSettings();
        idleCb.checked = settings.idleAnimation;
        idleCb.addEventListener("change", () => {
            const settings = getSettings();
            settings.idleAnimation = idleCb.checked;
            saveSettingsDebounced();
            updatePetAppearance();
        });
    }

    const reactCb = document.getElementById("pet-react-checkbox");
    if (reactCb) {
        const settings = getSettings();
        reactCb.checked = settings.reactToChat;
        reactCb.addEventListener("change", () => {
            const settings = getSettings();
            settings.reactToChat = reactCb.checked;
            saveSettingsDebounced();
        });
    }

    const speechCb = document.getElementById("pet-speech-checkbox");
    if (speechCb) {
        const settings = getSettings();
        speechCb.checked = settings.speechBubbleEnabled;
        speechCb.addEventListener("change", () => {
            const settings = getSettings();
            settings.speechBubbleEnabled = speechCb.checked;
            saveSettingsDebounced();
        });
    }

    const petNameInput = document.getElementById("pet-name-input");
    if (petNameInput) {
        const settings = getSettings();
        petNameInput.value = settings.petName || "";
        petNameInput.addEventListener("input", () => {
            const settings = getSettings();
            settings.petName = petNameInput.value;
            saveSettingsDebounced();
        });
    }

    const uploadInput = document.getElementById("pet-upload-input");
    const uploadBtn = document.getElementById("pet-upload-btn");
    if (uploadBtn && uploadInput) {
        uploadBtn.addEventListener("click", () => uploadInput.click());
        uploadInput.addEventListener("change", async () => {
            const file = uploadInput.files[0];
            if (!file) return;
            try {
                const petData = await handlePetImageUpload(file);
                const settings = getSettings();
                settings.customPets.push(petData);
                settings.currentPetId = petData.id;
                saveSettingsDebounced();
                updatePetAppearance();
                renderPetList();
                toastr.success(`桌宠「${petData.name}」上传成功！`);
                triggerReaction("jump");
                showSpeechBubble("新朋友来啦~🎉");
            } catch (err) {
                toastr.error(err.message);
            }
            uploadInput.value = "";
        });
    }

    const resetPosBtn = document.getElementById("pet-reset-position-btn");
    if (resetPosBtn) {
        resetPosBtn.addEventListener("click", () => {
            const settings = getSettings();
            settings.position = { x: 20, y: 80 };
            saveSettingsDebounced();
            updatePetPosition();
            toastr.info("桌宠位置已重置");
        });
    }

    const androidCb = document.getElementById("pet-android-checkbox");
    if (androidCb) {
        const settings = getSettings();
        androidCb.checked = settings.androidAppEnabled;
        androidCb.addEventListener("change", () => {
            const settings = getSettings();
            settings.androidAppEnabled = androidCb.checked;
            saveSettingsDebounced();
            if (settings.androidAppEnabled) {
                startAndroidBridge();
            } else {
                stopAndroidBridge();
            }
        });
    }

    const androidPortInput = document.getElementById("pet-android-port");
    if (androidPortInput) {
        const settings = getSettings();
        androidPortInput.value = settings.androidAppPort || 8765;
        androidPortInput.addEventListener("change", () => {
            const settings = getSettings();
            settings.androidAppPort = parseInt(androidPortInput.value) || 8765;
            saveSettingsDebounced();
            if (settings.androidAppEnabled) {
                stopAndroidBridge();
                setTimeout(() => startAndroidBridge(), 500);
            }
        });
    }

    const androidConnectBtn = document.getElementById("pet-android-connect-btn");
    if (androidConnectBtn) {
        androidConnectBtn.addEventListener("click", () => {
            startAndroidBridge();
        });
    }

    renderPetList();
}

async function initSettingsPanel() {
    try {
        const settingsContainer = await waitForElement("#extensions_settings");
        const response = await fetch(`${extensionFolderPath}/settings.html`);
        if (!response.ok) throw new Error(`HTTP ${response.status}`);
        const html = await response.text();
        $(settingsContainer).append(html);
        bindSettingsEvents();
    } catch (err) {
        console.error("[Pet] 初始化设置面板失败:", err);
    }
}

jQuery(async () => {
    try {
        const settings = getSettings();

        Object.keys(defaultSettings).forEach(key => {
            if (settings[key] === undefined) {
                settings[key] = JSON.parse(JSON.stringify(defaultSettings[key]));
            }
        });
        saveSettingsDebounced();

        if (settings.enabled) {
            createPetContainer();
        }

        await initSettingsPanel();

        eventSource.on(event_types.MESSAGE_RECEIVED, onChatMessage);
        eventSource.on(event_types.MESSAGE_SENT, onChatMessage);

        window.addEventListener("resize", () => {
            if (getSettings().enabled) {
                updatePetPosition();
            }
        });

        if (settings.androidAppEnabled) {
            setTimeout(() => startAndroidBridge(), 2000);
        }

        console.log("[Pet] 桌宠插件初始化完成");
    } catch (err) {
        console.error("[Pet] 初始化失败:", err);
    }
});
