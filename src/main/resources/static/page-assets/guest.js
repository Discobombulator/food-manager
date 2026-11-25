const cookieName = "mp_guest_v1";
const lifetime = 259200;
const now = () => Math.floor(Date.now() / 1000);
function fresh() {
    const createdAt = now();
    const seed = Array.from(crypto.getRandomValues(new Uint8Array(16)), byte => byte.toString(16).padStart(2, "0")).join("");
    return { createdAt, expiresAt: createdAt + lifetime, seed, choices: new Map() };
}
function cookieValue() {
    try {
        return document.cookie.split("; ").find(item => item.startsWith(cookieName + "="))
            ?.slice(cookieName.length + 1);
    } catch {
        return undefined;
    }
}

function writeCookie(value) {
    try {
        document.cookie = value;
        return true;
    } catch {
        return false;
    }
}
export function readGuest() {
    const value = cookieValue();
    if (!value)
        return { state: fresh(), reset: false };
    try {
        const [version, created, expires, seed, data, extra] = value.split(".");
        const createdAt = Number(created), expiresAt = Number(expires);
        if (version !== "1" || !Number.isSafeInteger(createdAt) || createdAt <= 0 ||
            createdAt > now() || expiresAt !== createdAt + lifetime || expiresAt <= now() ||
            !/^[0-9a-f]{32}$/.test(seed) || !/^[A-Za-z0-9_-]{0,2731}$/.test(data) ||
            extra !== undefined)
            throw new Error();
        const bytes = Uint8Array.from(atob(data.replace(/-/g, "+").replace(/_/g, "/")), char => char.charCodeAt(0));
        if (bytes.length % 4 || bytes.length > 2048)
            throw new Error();
        const view = new DataView(bytes.buffer);
        const choices = new Map();
        let previous = 0;
        for (let offset = 0; offset < bytes.length; offset += 4) {
            const packed = view.getUint32(offset);
            const key = packed >>> 2;
            const choice = packed & 3;
            if (key <= previous || !choice)
                throw new Error();
            choices.set(key, choice);
            previous = key;
        }
        return { state: { createdAt, expiresAt, seed, choices }, reset: false };
    }
    catch {
        return { state: fresh(), reset: true };
    }
}
export function saveGuest(state) {
    const remainingSeconds = state.expiresAt - now();
    if (state.choices.size > 512 || remainingSeconds <= 0)
        return false;
    const entries = [...state.choices].sort(([a], [b]) => a - b);
    if (entries.some(([key, choice]) => !Number.isSafeInteger(key) || key < 1 || key > 1073741823 ||
        !Number.isInteger(choice) || choice < 1 || choice > 3))
        return false;
    const bytes = new Uint8Array(entries.length * 4);
    const view = new DataView(bytes.buffer);
    entries.forEach(([key, choice], index) => view.setUint32(index * 4, key * 4 + choice));
    const encoded = btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
    const value = `1.${state.createdAt}.${state.expiresAt}.${state.seed}.${encoded}`;
    const cookie = `${cookieName}=${value}; Path=/; Max-Age=${remainingSeconds}; Expires=${new Date(state.expiresAt * 1000).toUTCString()}; SameSite=Lax` +
        (location.protocol === "https:" ? "; Secure" : "");
    if (new TextEncoder().encode(cookie).length > 3500) return false;
    return writeCookie(cookie) && cookieValue() === value;
}
export async function clearGuest(expected) {
    const clear = () => {
        const current = readGuest().state;
        if (current.seed !== expected.seed || current.expiresAt !== expected.expiresAt ||
            current.choices.size !== expected.choices.size ||
            [...expected.choices].some(([key, choice]) => current.choices.get(key) !== choice))
            return false;
        const deletion = `${cookieName}=; Path=/; Max-Age=0; SameSite=Lax` +
            (location.protocol === "https:" ? "; Secure" : "");
        return writeCookie(deletion) && !cookieValue();
    };
    return navigator.locks ? navigator.locks.request(cookieName, clear) : clear();
}
