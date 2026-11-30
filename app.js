const $=id=>document.getElementById(id);
const chat=$("chat"), promptBox=$("prompt");
let apiKey=localStorage.getItem("jarvis_gemini_key")||"";
$("apiKey").value=apiKey;
function addBubble(text,who="bot"){const d=document.createElement("div");d.className="bubble "+who;d.textContent=text;chat.appendChild(d);chat.scrollTop=chat.scrollHeight;return d}
function say(text){if(!$("speakReply").checked||!("speechSynthesis" in window))return; speechSynthesis.cancel();const u=new SpeechSynthesisUtterance(text);u.lang=$("voiceLang").value; speechSynthesis.speak(u)}
function setStatus(t,online=false){$("status").textContent=t;$("mode").textContent=online?"ONLINE":"OFFLINE";$("mode").style.color=online?"#8df0ae":"#8ddcff"}
function openUrl(url){window.open(url,"_blank","noopener")}
function offlineCommand(raw){
 const q=raw.toLowerCase().trim();
 if(/समय|time/.test(q)){const t=new Intl.DateTimeFormat("hi-IN",{hour:"numeric",minute:"2-digit"}).format(new Date());return "अभी समय है "+t+"।"}
 if(/तारीख|दिनांक|date|आज कौन सा दिन/.test(q)){return "आज "+new Intl.DateTimeFormat("hi-IN",{dateStyle:"full"}).format(new Date())+" है।"}
 if(/youtube|यूट्यूब/.test(q)){openUrl("https://m.youtube.com");return "YouTube खोल रहा हूँ।"}
 if(/google|गूगल|search|सर्च/.test(q)){const term=raw.replace(/google|गूगल|search|सर्च/ig,"").trim();openUrl("https://www.google.com/search?q="+encodeURIComponent(term||""));return term?"Google पर खोज रहा हूँ।":"Google खोल रहा हूँ।"}
 if(/calculator|कैलकुलेटर/.test(q)){openUrl("intent://calculator#Intent;scheme=android-app;end");return "अगर फोन अनुमति दे तो कैलकुलेटर खुलेगा।"}
 if(/help|मदद|क्या कर/.test(q))return "ऑफलाइन कमांड: समय बताओ, तारीख बताओ, YouTube खोलो, Google खोलो। बाकी सवालों के लिए Gemini API key और इंटरनेट चाहिए।";
 return null;
}
async function askGemini(text){
 if(!apiKey)throw new Error("AI चालू करने के लिए Settings में Gemini API key जोड़ें। API key Google AI Studio से बनाई जा सकती है।");
 const endpoint="https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent?key="+encodeURIComponent(apiKey);
 const res=await fetch(endpoint,{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({systemInstruction:{parts:[{text:"तुम MY JARVIS नाम के मददगार हिंदी-अंग्रेज़ी मोबाइल सहायक हो। जवाब सरल, सुरक्षित और संक्षिप्त दो। फोन के ऐसे काम करने का दावा मत करो जिन्हें वास्तव में execute नहीं किया गया।"}]},contents:[{role:"user",parts:[{text}]}],generationConfig:{temperature:0.7,maxOutputTokens:700}})});
 const data=await res.json();
 if(!res.ok)throw new Error(data.error?.message||"AI सेवा से जवाब नहीं मिला।");
 return data.candidates?.[0]?.content?.parts?.map(p=>p.text||"").join("")||"मुझे जवाब नहीं मिला।";
}
async function send(text){
 text=(text||promptBox.value).trim();if(!text)return;promptBox.value="";
 addBubble(text,"user");setStatus("सोच रहा हूँ…");
 const local=offlineCommand(text);
 if(local){addBubble(local);say(local);setStatus("मैं तैयार हूँ।");return}
 if(!navigator.onLine){const msg="इंटरनेट बंद है। यह कमांड अभी ऑफलाइन उपलब्ध नहीं है।";addBubble(msg);say(msg);setStatus("ऑफलाइन");return}
 const wait=addBubble("JARVIS सोच रहा है…");
 try{const answer=await askGemini(text);wait.textContent=answer;say(answer);setStatus("AI से जुड़ा हूँ",true)}
 catch(e){wait.textContent="⚠ "+e.message;setStatus("कनेक्शन जाँचें")}
}
$("send").addEventListener("click",()=>send());
promptBox.addEventListener("keydown",e=>{if(e.key==="Enter")send()});
document.querySelectorAll("[data-cmd]").forEach(b=>b.addEventListener("click",()=>send(b.dataset.cmd)));
$("saveKey").onclick=()=>{apiKey=$("apiKey").value.trim();if(apiKey)localStorage.setItem("jarvis_gemini_key",apiKey);else localStorage.removeItem("jarvis_gemini_key");addBubble(apiKey?"Gemini key इस डिवाइस के ब्राउज़र में सेव हो गई।":"API key खाली है।");};
$("clearKey").onclick=()=>{apiKey="";$("apiKey").value="";localStorage.removeItem("jarvis_gemini_key");addBubble("सेव की गई API key हटा दी गई।")};
$("mic").onclick=()=>{
 const SR=window.SpeechRecognition||window.webkitSpeechRecognition;
 if(!SR){addBubble("इस ब्राउज़र में voice recognition उपलब्ध नहीं है। Chrome अपडेट करें या टाइप करके कमांड दें।");return}
 const r=new SR();r.lang=$("voiceLang").value;r.interimResults=false;r.maxAlternatives=1;
 setStatus("सुन रहा हूँ…");r.onresult=e=>{promptBox.value=e.results[0][0].transcript;send(promptBox.value)};r.onerror=e=>{addBubble("माइक समस्या: "+e.error+". माइक्रोफोन अनुमति जाँचें।");setStatus("मैं तैयार हूँ।")};r.onend=()=>{if($("status").textContent==="सुन रहा हूँ…")setStatus("मैं तैयार हूँ।")};r.start();
};
window.addEventListener("online",()=>setStatus("इंटरनेट उपलब्ध",true));
window.addEventListener("offline",()=>setStatus("ऑफलाइन"));
if("serviceWorker" in navigator)window.addEventListener("load",()=>navigator.serviceWorker.register("./sw.js").catch(()=>{}));
setStatus(navigator.onLine?"मैं तैयार हूँ।":"ऑफलाइन");
