/**
 * Lightweight browser Web Speech API adapter (STT + TTS) with clean fallback reporting.
 * Kept isolated so it never interferes with SSE streaming or message cancellation.
 */

export function isWebSttSupported() {
  return typeof window !== 'undefined' && Boolean(window.SpeechRecognition || window.webkitSpeechRecognition);
}

export function isWebTtsSupported() {
  return typeof window !== 'undefined' && 'speechSynthesis' in window && typeof SpeechSynthesisUtterance !== 'undefined';
}

export function createSpeechRecognizer({
  lang = 'en-IN',
  onInterim = () => {},
  onFinal = () => {},
  onError = () => {},
  onEnd = () => {},
} = {}) {
  if (!isWebSttSupported()) {
    return null;
  }
  const Ctor = window.SpeechRecognition || window.webkitSpeechRecognition;
  const rec = new Ctor();
  rec.continuous = true;
  rec.interimResults = true;
  rec.lang = lang;

  rec.onresult = (event) => {
    let interim = '';
    let finalChunk = '';
    for (let i = event.resultIndex; i < event.results.length; i += 1) {
      const transcript = event.results[i][0]?.transcript || '';
      if (event.results[i].isFinal) {
        finalChunk += transcript;
      } else {
        interim += transcript;
      }
    }
    if (finalChunk) onFinal(finalChunk.trim());
    onInterim(interim.trim());
  };

  rec.onerror = (event) => {
    onError(event?.error || 'speech_error');
  };

  rec.onend = () => {
    onEnd();
  };

  return rec;
}

export function speakText(
  text,
  { lang = 'en-IN', rate = 1.0, voiceName = '', onStart = () => {}, onEnd = () => {}, onError = () => {} } = {}
) {
  if (!isWebTtsSupported()) {
    onError('Browser text-to-speech is not supported.');
    return false;
  }
  const clean = String(text || '')
    .replace(/```[\s\S]*?```/g, ' code block ')
    .replace(/\[pause(?:\s+\d+(?:\.\d+)?(?:ms|s)?)?\s*]/gi, ' ... ')
    .replace(/\[(slow|fast|low|high|stress)\]([\s\S]*?)\[\/\1\]/gi, '$2')
    .replace(/[#*_`>]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  if (!clean) return false;

  window.speechSynthesis.cancel();
  const utter = new SpeechSynthesisUtterance(clean);
  utter.lang = lang;
  utter.rate = Math.min(2.0, Math.max(0.6, Number(rate) || 1.0));
  if (voiceName) {
    const match = window.speechSynthesis.getVoices().find((v) => v.name === voiceName);
    if (match) utter.voice = match;
  }
  utter.onstart = onStart;
  utter.onend = onEnd;
  utter.onerror = () => onError('Speech synthesis failed.');
  window.speechSynthesis.speak(utter);
  return true;
}

export function stopSpeaking() {
  if (isWebTtsSupported()) {
    window.speechSynthesis.cancel();
  }
}
