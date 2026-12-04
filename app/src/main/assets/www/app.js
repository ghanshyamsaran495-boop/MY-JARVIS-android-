const $=id=>document.getElementById(id);
const chat=$("chat"),promptBox=$("prompt");
function loadSecret(name,legacyKey){let value="";try{value=window.AndroidJarvis?.getSecureSecret?.(name)||"";if(!value){const legacy=localStorage.getItem(legacyKey)||"";if(legacy&&window.AndroidJarvis?.setSecureSecret?.(name,legacy)){value=legacy;localStorage.removeItem(legacyKey)}}}catch(_){value=localStorage.getItem(legacyKey)||""}return value}
let apiKey=loadSecret("gemini","jarvis_gemini_key");$("apiKey").value=apiKey;
function addBubble(text,who="bot"){const d=document.createElement("div");d.className="bubble "+who;d.textContent=text;chat.appendChild(d);chat.scrollTop=chat.scrollHeight;return d}
let elevenKey=loadSecret("elevenlabs","jarvis_eleven_key");let elevenAudio=null;
if($("elevenKey"))$("elevenKey").value=elevenKey;
let elevenRequestCounter=0;const elevenSpeakPending=new Map();
function handleElevenAuthError(message){
 const value=String(message||"");
 if(!/HTTP\s*401|invalid_api_key|unauthorized/i.test(value))return false;
 if($("elevenVoice"))$("elevenVoice").value="";
 localStorage.removeItem("jarvis_eleven_voice");
 addBubble("ElevenLabs API Key अमान्य है। अभी फोन की Default Voice इस्तेमाल होगी। सही API Key मिलने पर Settings में बदलें।");
 return true;
}
window.onElevenSpeakResult=(id,ok,message)=>{const pending=elevenSpeakPending.get(id);if(!pending)return;clearTimeout(pending.timer);elevenSpeakPending.delete(id);if(!ok&&message&&!handleElevenAuthError(message))addBubble("Online आवाज़ नहीं चली; फोन की आवाज़ इस्तेमाल होगी।");pending.resolve(!!ok)};
function speakEleven(text){const voice=$("elevenVoice")?.value;if(!elevenKey||!voice||!window.AndroidJarvis?.speakElevenLabs)return Promise.resolve(false);const id="eleven-"+(++elevenRequestCounter);return new Promise(resolve=>{const timer=setTimeout(()=>{elevenSpeakPending.delete(id);addBubble("Online voice का जवाब देर से आया; फोन की आवाज़ इस्तेमाल कर रहा हूँ।");resolve(false)},45000);elevenSpeakPending.set(id,{resolve,timer});try{AndroidJarvis.speakElevenLabs(elevenKey,voice,text,id)}catch(e){clearTimeout(timer);elevenSpeakPending.delete(id);addBubble("ElevenLabs आवाज़ नहीं चली: "+e.message);resolve(false)}})}
function selectedSpeechLanguage(){const selected=$("voiceLang")?.value||"auto";return selected==="auto"?"hi-IN":selected}
function browserSpeak(text){if(!("speechSynthesis"in window))return false;try{speechSynthesis.cancel();const u=new SpeechSynthesisUtterance(text);u.lang=selectedSpeechLanguage();speechSynthesis.speak(u);return true}catch(_){return false}}
let lastPhoneSpeakText="";
window.onPhoneSpeakError=message=>{if(message)addBubble(message);browserSpeak(lastPhoneSpeakText)};
window.onPhoneTtsReady=ready=>{if(ready)loadPhoneVoices();else addBubble("फोन की Text-to-Speech सेवा शुरू नहीं हुई। Google Speech Services अपडेट/चालू करें।")};
function say(text){if(!$("speakReply")?.checked)return;if(window.AndroidJarvis?.stopSpeech)AndroidJarvis.stopSpeech();if(window.AndroidJarvis?.stopElevenLabs)AndroidJarvis.stopElevenLabs();if(elevenKey&&$("elevenVoice")?.value){speakEleven(text).then(ok=>{if(!ok)phoneSpeak(text)});return}phoneSpeak(text)}
function phoneSpeak(text){lastPhoneSpeakText=text;if(window.AndroidJarvis?.stopElevenLabs)AndroidJarvis.stopElevenLabs();if(window.AndroidJarvis?.speak){try{if(AndroidJarvis.speak(text,selectedSpeechLanguage()))return}catch(e){addBubble("फोन की आवाज़: "+e.message)}}browserSpeak(text)}
function loadPhoneVoices(){
 const select=$("defaultVoice");if(!select)return;
 const language=selectedSpeechLanguage();
 select.replaceChildren();
 const system=document.createElement("option");system.value="";system.textContent="System Default";select.appendChild(system);
 if(window.AndroidJarvis?.getDefaultVoices){
  try{
   const voices=JSON.parse(AndroidJarvis.getDefaultVoices(language)||"[]");
   voices.forEach(v=>{const option=document.createElement("option");option.value=v.name;option.textContent=v.name+" ("+v.locale+")"+(v.networkRequired?" — Online":"");select.appendChild(option)});
  }catch(e){addBubble("फोन की आवाज़ें लोड नहीं हुईं: "+e.message)}
 }else if("speechSynthesis"in window){
  speechSynthesis.getVoices().filter(v=>v.lang.toLowerCase().startsWith(language.slice(0,2).toLowerCase())).forEach(v=>{const option=document.createElement("option");option.value=v.voiceURI;option.textContent=v.name+" ("+v.lang+")";select.appendChild(option)});
 }
 const saved=localStorage.getItem("jarvis_phone_voice")||"";
 if([...select.options].some(o=>o.value===saved))select.value=saved;
}


// Hey Jarvis native wake-word callback; acknowledge only "Yes."
window.onWakeWordDetected=()=>{try{if(window.AndroidJarvis?.speakWakeAcknowledgement){AndroidJarvis.speakWakeAcknowledgement();}else{addBubble("Wake acknowledgement सुविधा उपलब्ध नहीं है।");}}catch(e){addBubble("Wake acknowledgement error: "+e.message);}};
let wakeActive=false;
function setWakeState(active){wakeActive=!!active;const b=$("wakeToggle");if(b){b.textContent=wakeActive?"🎙️ Hey Jarvis: ON":"🎙️ Hey Jarvis: OFF";b.setAttribute("aria-pressed",String(wakeActive));} $("wakeStatus").textContent=wakeActive?"Screen ON रहते Hey Jarvis सुन रहा है। Screen OFF पर microphone और listening service बंद हो जाएँगे। App वापस खोलने पर Wake Word खुद चालू नहीं होगा; ON दबाकर चालू करें।":"Wake word बंद है। चालू करने के लिए ON दबाएँ।";}
window.onWakeWordStarting=()=>setWakeState(true);
window.onWakeWordStatus=active=>setWakeState(active);
window.onWakeWordError=message=>{setWakeState(false);$("wakeStatus").textContent="Wake word error: "+message;addBubble("Wake word: "+message);};
function startWake(){if(window.AndroidJarvis?.startHeyJarvis){AndroidJarvis.startHeyJarvis();}else addBubble("यह सुविधा Android ऐप में उपलब्ध है।");}
if($("wakeToggle")) $("wakeToggle").onclick=()=>{if(wakeActive){window.AndroidJarvis?.stopHeyJarvis?.();setWakeState(false);}else startWake();};
if($("wakeStart")) $("wakeStart").onclick=startWake;
if($("wakeStop")) $("wakeStop").onclick=()=>{if(window.AndroidJarvis?.stopHeyJarvis)AndroidJarvis.stopHeyJarvis();setWakeState(false);};
function setStatus(t,online=false){$("status").textContent=t;$("mode").textContent=online?"ONLINE":"OFFLINE"}
function openUrl(url){if(window.AndroidJarvis?.openExternal)AndroidJarvis.openExternal(url);else window.open(url,"_blank","noopener")}
function launchApp(id){if(window.AndroidJarvis?.launchApp)return !!AndroidJarvis.launchApp(id);addBubble("ऐप खोलने के लिए Android ऐप ज़रूरी है।");return false}
function launchAnyApp(name){if(window.AndroidJarvis?.launchAppByName)return !!AndroidJarvis.launchAppByName(name);addBubble("यह सुविधा Android ऐप में उपलब्ध है।");return false}
window.onNativeAppLaunchResult=(message)=>addBubble(message);
function offlineCommand(raw){const q=raw.toLowerCase().trim();
 // Explicit, user-directed accessibility actions. Never infer actions from AI replies.
 if(/स्क्रीन पढ़ो|स्क्रीन पढ़कर सुनाओ|read screen|^(back|go back|वापस|पीछे जाओ)$|^(home|go home|होम|होम स्क्रीन)$|scroll down|scroll up|नीचे स्क्रॉल|ऊपर स्क्रॉल|नीचे करो|ऊपर करो|^(tap |क्लिक |दबाओ )/.test(q)){
  if(!window.AndroidJarvis?.accessibilityCommand)return "Accessibility सेवा Android ऐप में उपलब्ध नहीं है।";
  const ok=window.AndroidJarvis.accessibilityCommand(raw);
  if(ok)return "आपका Accessibility command पूरा किया जा रहा है।";
  return window.AndroidJarvis.isAccessibilityServiceEnabled?.()?"यह विकल्प नहीं मिला या कार्रवाई पूरी नहीं हुई।":"पहले Accessibility सेटिंग में MY JARVIS Voice Accessibility चालू करें।";
 }

 // Route supported Android device controls to the native bridge before AI fallback.
 if(/wifi|wi-fi|वाइफाई|bluetooth|ब्लूटूथ|settings|सेटिंग|alarm|अलार्म/.test(q)&&window.AndroidJarvis?.executeCommand){
  const ok=window.AndroidJarvis.executeCommand(raw);
  if(ok)return /wifi|wi-fi|वाइफाई/.test(q)?"Wi-Fi settings खोल रहा हूँ।":/bluetooth|ब्लूटूथ/.test(q)?"Bluetooth settings खोल रहा हूँ।":/alarm|अलार्म/.test(q)?"Alarm सेट करने का पेज खोल रहा हूँ।":"फोन की Settings खोल रहा हूँ।";
 }
const appCommands=[
 [/whatsapp|व्हाट्सऐप|वाट्सऐप/,"whatsapp","WhatsApp"],
 [/instagram|इंस्टाग्राम/,"instagram","Instagram"],
 [/facebook|फेसबुक/,"facebook","Facebook"],
 [/chrome|क्रोम/,"chrome","Chrome"],
 [/youtube|यूट्यूब/,"youtube","YouTube"],
 [/gmail|जीमेल/,"gmail","Gmail"],
 [/maps|map|मैप|गूगल मैप/,"maps","Google Maps"],
 [/free\s?fire\s?max|फ्री\s?फायर\s?मैक्स/,"freefiremax","Free Fire MAX"],
 [/free\s?fire|फ्री\s?फायर|फ्रीफायर/,"freefire","Free Fire"]
];
if(/youtube|यूट्यूब/.test(q)){return launchApp("youtube")?"YouTube ऐप खोल रहा हूँ।":"YouTube ऐप नहीं खुल पाया। देखें कि ऐप फोन में इंस्टॉल है या नहीं।"}
 if(/खोल|खोलो|खोलना|khol|kholo|kholna|kolho|kolholo|khol lo|khol do|open|चलाओ|चालू करो|chalao|launch|start/.test(q)){const match=appCommands.find(x=>x[0].test(q));if(match){return launchApp(match[1])?match[2]+" ऐप खोल रहा हूँ।":match[2]+" ऐप नहीं खुल पाया।"}return launchAnyApp(raw)?"ऐप खोल रहा हूँ।":"यह ऐप नहीं खुल पाया।"}

if(/समय|time/.test(q))return "अभी समय है "+new Intl.DateTimeFormat("hi-IN",{hour:"numeric",minute:"2-digit"}).format(new Date())+"।";
if(/तारीख|दिनांक|date|आज कौन सा दिन/.test(q))return "आज "+new Intl.DateTimeFormat("hi-IN",{dateStyle:"full"}).format(new Date())+" है।";
if(/youtube|यूट्यूब/.test(q)){openUrl("https://m.youtube.com");return "YouTube खोल रहा हूँ।"}
if(/google|गूगल|search|सर्च/.test(q)){const term=raw.replace(/google|गूगल|search|सर्च/ig,"").trim();openUrl("https://www.google.com/search?q="+encodeURIComponent(term));return term?"Google पर खोज रहा हूँ।":"Google खोल रहा हूँ।"}
if(/calculator|कैलकुलेटर/.test(q)){openUrl("intent://calculator#Intent;scheme=android-app;end");return "अगर फोन अनुमति दे तो कैलकुलेटर खुलेगा।"}
if(/help|मदद|क्या कर/.test(q))return "ऑफलाइन कमांड: समय, तारीख, YouTube, Google और Calculator। अन्य सवालों के लिए इंटरनेट और Gemini API key चाहिए।";return null}
let nativeRequestCounter=0;
const nativePending=new Map();
window.onNativeGeminiResponse=(result)=>{const pending=nativePending.get(result.id);if(!pending)return;nativePending.delete(result.id);if(result.text.startsWith("ERROR: "))pending.reject(new Error(result.text.slice(7)));else pending.resolve(result.text)};
function buildMemoryContext(){
 const items=getMemories().slice(-20).map(v=>String(v).slice(0,300));
 return items.length?"उपयोगकर्ता की सेव की गई Memory (इसे निजी संदर्भ मानो; जरूरत होने पर ही उपयोग करो):\n"+items.map((v,i)=>(i+1)+". "+v).join("\n")+"\n\n":"";
}
async function askGemini(text){
 if(!apiKey)throw new Error("AI चालू करने के लिए Settings में Gemini API key जोड़ें।");
 const promptWithMemory=buildMemoryContext()+"वर्तमान संदेश: "+text;
 if(window.AndroidJarvis?.askGemini){
  const id="req-"+(++nativeRequestCounter);
  return new Promise((resolve,reject)=>{nativePending.set(id,{resolve,reject});AndroidJarvis.askGemini(apiKey,promptWithMemory,id)});
 }
 const endpoint="https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent";
 const res=await fetch(endpoint,{method:"POST",headers:{"Content-Type":"application/json","x-goog-api-key":apiKey},body:JSON.stringify({systemInstruction:{parts:[{text:"तुम MY JARVIS नाम के मददगार हिंदी-अंग्रेज़ी मोबाइल सहायक हो। जवाब सरल, सुरक्षित और संक्षिप्त दो। फोन के ऐसे काम करने का दावा मत करो जिन्हें वास्तव में execute नहीं किया गया।"}]},contents:[{role:"user",parts:[{text:promptWithMemory}]}],generationConfig:{temperature:.7,maxOutputTokens:700}})});
 const data=await res.json();if(!res.ok)throw new Error(data.error?.message||"AI सेवा से जवाब नहीं मिला।");
 return data.candidates?.[0]?.content?.parts?.map(p=>p.text||"").join("")||"मुझे जवाब नहीं मिला।";
}
async function send(text){text=(text||promptBox.value).trim();if(!text)return;promptBox.value="";addBubble(text,"user");setStatus("सोच रहा हूँ…");const local=offlineCommand(text);if(local){addBubble(local);if(/समय|time|तारीख|दिनांक|date|आज कौन सा दिन|help|मदद|क्या कर/i.test(text))say(local);setStatus("मैं तैयार हूँ।");return}if(!navigator.onLine){const msg="इंटरनेट बंद है। यह कमांड अभी ऑफलाइन उपलब्ध नहीं है।";addBubble(msg);setStatus("ऑफलाइन");return}const wait=addBubble("JARVIS…");try{const answer=await askGemini(text);wait.textContent=answer;say(answer);setStatus("AI से जुड़ा हूँ",true)}catch(e){wait.textContent="⚠ "+e.message;setStatus("कनेक्शन जाँचें")}}
$("send").addEventListener("click",()=>send());promptBox.addEventListener("keydown",e=>{if(e.key==="Enter")send()});document.querySelectorAll("[data-cmd]").forEach(b=>b.addEventListener("click",()=>send(b.dataset.cmd)));
$("saveKey").onclick=()=>{apiKey=$("apiKey").value.trim();const ok=apiKey?!!window.AndroidJarvis?.setSecureSecret?.("gemini",apiKey):!!window.AndroidJarvis?.deleteSecureSecret?.("gemini");if(!ok&&apiKey){addBubble("सुरक्षित storage में key सेव नहीं हुई। Android ऐप अपडेट करें।");return}localStorage.removeItem("jarvis_gemini_key");addBubble(apiKey?"Gemini key सुरक्षित encrypted storage में सेव हो गई।":"API key हटा दी गई।")};
$("clearKey").onclick=()=>{apiKey="";$("apiKey").value="";window.AndroidJarvis?.deleteSecureSecret?.("gemini");localStorage.removeItem("jarvis_gemini_key");addBubble("सेव की गई API key हटा दी गई।")};
window.onNativeVoiceResult=(spoken)=>{if(spoken.startsWith("ERROR: "))addBubble(spoken.slice(7));else if(spoken){promptBox.value=spoken;send(spoken)}else addBubble("आवाज़ समझ नहीं आई। कृपया दोबारा साफ़ बोलें।");setStatus("मैं तैयार हूँ।")};
$("mic").onclick=()=>{if(window.AndroidJarvis?.startVoiceRecognition){setStatus("सुन रहा हूँ…");AndroidJarvis.startVoiceRecognition($("voiceLang").value);return}const SR=window.SpeechRecognition||window.webkitSpeechRecognition;if(!SR){addBubble("इस ब्राउज़र में voice recognition उपलब्ध नहीं है।");return}const r=new SR();r.lang=selectedSpeechLanguage();r.interimResults=false;r.maxAlternatives=1;setStatus("सुन रहा हूँ…");r.onresult=e=>{promptBox.value=e.results[0][0].transcript;send(promptBox.value)};r.onerror=e=>{addBubble("माइक समस्या: "+e.error);setStatus("मैं तैयार हूँ।")};r.onend=()=>setStatus("मैं तैयार हूँ।");r.start()};
window.addEventListener("online",()=>setStatus("इंटरनेट उपलब्ध",true));window.addEventListener("offline",()=>setStatus("ऑफलाइन"));setStatus(navigator.onLine?"मैं तैयार हूँ।":"ऑफलाइन");

// Local memory: stored only in this app's WebView storage on this phone.
const MEMORY_KEY="my_jarvis_memory_v1";
function getMemories(){try{return JSON.parse(localStorage.getItem(MEMORY_KEY)||"[]")}catch(_){return []}}
function renderMemories(){const box=$("memoryList");if(!box)return;box.replaceChildren();const items=getMemories();if(!items.length){box.textContent="अभी कोई Memory सेव नहीं है।";return}items.forEach((item,index)=>{const row=document.createElement("div");row.className="bubble bot";const span=document.createElement("span");span.textContent=item;const del=document.createElement("button");del.textContent="हटाएँ";del.onclick=()=>{const next=getMemories();next.splice(index,1);localStorage.setItem(MEMORY_KEY,JSON.stringify(next));renderMemories()};row.append(span,del);box.appendChild(row)})}
if($("saveMemory"))$("saveMemory").onclick=()=>{const value=$("memoryInput").value.trim();if(!value)return;const items=getMemories();items.push(value);localStorage.setItem(MEMORY_KEY,JSON.stringify(items));$("memoryInput").value="";renderMemories();addBubble("यह बात इस फोन की JARVIS Memory में सेव हो गई।")};
if($("clearMemory"))$("clearMemory").onclick=()=>{if(confirm("क्या सारी Memory हटानी है?")){localStorage.removeItem(MEMORY_KEY);renderMemories();addBubble("सारी Memory हटा दी गई।")}};
renderMemories();
function showFacebookGuide(topic="all"){
 const guides={
 all:"MY JARVIS — FACEBOOK PAGE MONETIZATION COMPLETE GUIDE\n\nA) PAGE की तैयारी\n1. Facebook पर Page बनाओ या अपनी मौजूदा Page चुनो।\n2. Page का नाम, category, bio, profile photo, cover और contact details सही रखो।\n3. Page access में केवल भरोसेमंद लोगों को जरूरत के मुताबिक access दो।\n4. Two-factor authentication चालू रखो और किसी को password/OTP मत दो।\n\nB) PROFESSIONAL DASHBOARD और ELIGIBILITY\n1. Facebook app में अपनी Page खोलो।\n2. Professional Dashboard > Monetization खोलो। कंप्यूटर पर https://business.facebook.com/ में Page चुनकर Monetization खोलो।\n3. Content Monetization, Stars, Subscriptions और दूसरे उपलब्ध tools का status देखो।\n4. Ready to set up दिखे तो उस tool को खोलकर terms पढ़ो और setup पूरा करो। Not eligible दिखे तो कारण/criteria पढ़ो।\n5. Content Monetization अभी invite/interest based हो सकता है। Professional Dashboard > Monetization > Content Monetization में invitation या interest form दिखे तो वहीं से आगे बढ़ो। Interest भेजना approval की guarantee नहीं है।\n\nC) CONTENT से कमाई\nFacebook Content Monetization eligible Reels, longer videos, Stories, photos और text posts के performance पर आधारित हो सकता है। Qualified Views, Earnings Rate और Non-Qualified Views जैसे metrics देखें। हर view paid नहीं होता।\n\nD) ORIGINAL CONTENT और COPYRIGHT\n1. खुद shoot, record, write या design किया हुआ content प्राथमिकता से डालो।\n2. दूसरों की clips, movie scenes, TV clips, songs या watermark वाले videos सीधे repost मत करो।\n3. Licensed/sourced footage हो तो meaningful original narration, analysis, explanation या creative contribution जोड़ो; केवल crop, border, speed या subtitles बदलना पर्याप्त नहीं हो सकता।\n4. Music, photos और clips के rights/permission का ध्यान रखो।\n5. Fake likes, bought followers, engagement bait और misleading claims से बचो।\n\nE) POLICY और ACCOUNT STATUS\n1. Meta Business Suite > Monetization में Status/Policy issues देखो।\n2. Facebook Account Status और Support Inbox भी check करो।\n3. जिस post पर issue है उसका reason पढ़ो; जरूरत हो तो content edit/remove करो।\n4. गलती से violation लगा हो तो उपलब्ध Request Review/Appeal विकल्प इस्तेमाल करो। Review का नतीजा Meta तय करता है।\n\nF) STARS, SUBSCRIPTIONS और BRAND DEALS\nMonetization tab में Stars और Subscriptions की eligibility अलग-अलग check करो। Stars enable होने पर fans eligible content/live पर Stars भेज सकते हैं। Subscriptions उपलब्ध हों तो exclusive content/benefits तय करो। Brand partnership में paid partnership disclosure और branded content rules follow करो।\n\nG) PAYOUT SETUP\n1. Monetization tool में Get Started/Set up payouts चुनो।\n2. अपना सही legal name, country, account type और मांगी गई tax details भरो।\n3. Meta द्वारा उपलब्ध payout method चुनो और bank/account details ध्यान से verify करो।\n4. Payout status, verification और minimum threshold अपने dashboard में check करो। किसी दूसरे का bank या गलत जानकारी मत दो।\n5. OTP, password या payout details किसी अनजान व्यक्ति को मत बताओ।\n\nH) GROWTH ROUTINE\n1. एक clear niche चुनो—जैसे gaming, education, comedy, devotional या local information।\n2. नियमित original Reels और useful posts बनाओ। शुरुआत में strong hook, साफ audio/video और स्पष्ट ending रखो।\n3. Comments का जवाब दो और audience से genuine बातचीत करो।\n4. Insights में retention, watch time, shares, saves, qualified views और non-qualified reasons देखो।\n5. जो format अच्छा perform करे, उसी विषय पर नए original ideas बनाओ; एक ही clip बार-बार repost मत करो।\n\nI) IMPORTANT\nकोई fixed follower/view number सभी monetization tools के लिए लागू नहीं है। Eligibility, invitation, country availability, payout threshold और earnings account तथा program के हिसाब से बदल सकते हैं। कोई भी व्यक्ति पैसे लेकर guaranteed monetization दिलाने का दावा करे तो सावधान रहो।",
 eligibility:"ELIGIBILITY CHECK\n1. Facebook Page खोलो और सही Page select करो।\n2. Professional Dashboard > Monetization खोलो।\n3. Desktop पर Meta Business Suite > Monetization > Status देखें।\n4. Content Monetization, Stars और Subscriptions को अलग-अलग check करो।\n5. Ready to set up, Not eligible या Invite/Express interest status को ध्यान से पढ़ो।\n6. Policy issues में हर warning का कारण खोलो।\n7. Content Monetization के लिए invitation/interest form उपलब्ध हो सकता है; interest भेजना approval की guarantee नहीं।\nOfficial dashboard: https://business.facebook.com/",
 policy:"POLICY और COPYRIGHT GUIDE\n• Original video, voice, writing और images इस्तेमाल करो।\n• दूसरों के movie/TV clips, songs या Reels download करके repost मत करो।\n• किसी और का footage इस्तेमाल हो तो permission/license और अपना meaningful contribution जरूरी हो सकता है।\n• केवल crop, border, speed या watermark बदलकर repost करना original content नहीं बनाता।\n• Fake engagement, bought followers, spam और misleading captions से बचो।\n• Monetization > Policy Issues, Account Status और Support Inbox नियमित देखो।\n• गलत decision लगे तो dashboard में Request Review/Appeal चुनो।",
 payout:"PAYOUT SETUP GUIDE\n1. Professional Dashboard या Meta Business Suite > Monetization खोलो।\n2. Eligible tool में Get Started/Set up payouts चुनो।\n3. सही legal name, country, account type और tax information भरो।\n4. Dashboard में उपलब्ध bank/payment method जोड़ो।\n5. Verification और payout status पूरा होने तक dashboard check करो।\n6. किसी को password, OTP या payout login मत दो।\nPayout threshold, timing और supported methods देश तथा account के अनुसार अलग हो सकते हैं।",
 growth:"FACEBOOK GROWTH PLAN\n• एक niche चुनो और audience की जरूरत समझो।\n• हर Reel के पहले 2–3 seconds में मजबूत hook रखो।\n• साफ आवाज, अच्छी रोशनी और original script/footage इस्तेमाल करो।\n• एक नियमित schedule बनाओ जिसे लंबे समय तक निभा सको।\n• Comments का जवाब दो; नकली engagement मत खरीदो।\n• Insights में watch time, retention, shares, saves और qualified views देखो।\n• सफल topic पर नए angles बनाओ, वही video बार-बार upload मत करो।"
 };
 addBubble(guides[topic]||guides.all);
}
document.querySelectorAll("[data-fb]").forEach(button=>button.addEventListener("click",()=>{
 const key=button.dataset.fbGuide;
 if(key){showFacebookGuide(key);return}
 if(/eligibility|monetization eligibility|policy status/i.test(button.dataset.fb)){showFacebookGuide("eligibility");return}
 send(button.dataset.fb)
}));
if($("metaSuite"))$("metaSuite").onclick=()=>openUrl("https://business.facebook.com/");

if($("saveElevenKey"))$("saveElevenKey").onclick=()=>{elevenKey=$("elevenKey").value.trim();const ok=elevenKey?!!window.AndroidJarvis?.setSecureSecret?.("elevenlabs",elevenKey):!!window.AndroidJarvis?.deleteSecureSecret?.("elevenlabs");if(!ok&&elevenKey){addBubble("सुरक्षित storage में key सेव नहीं हुई। Android ऐप अपडेट करें।");return}localStorage.removeItem("jarvis_eleven_key");addBubble(elevenKey?"ElevenLabs key encrypted storage में सुरक्षित सेव हो गई।":"ElevenLabs key हटा दी गई।")};
function renderElevenVoices(data){if(data.error){if(handleElevenAuthError(data.error))return;throw new Error(data.error)}const select=$("elevenVoice");select.replaceChildren();const voices=(data.voices||[]).slice().sort((a,b)=>{const ag=String(a.labels?.gender||"").toLowerCase()==="male"?1:0;const bg=String(b.labels?.gender||"").toLowerCase()==="male"?1:0;return bg-ag});voices.forEach(v=>{const option=document.createElement("option");option.value=v.voice_id;const gender=String(v.labels?.gender||"").toLowerCase();option.textContent=v.name+(gender==="male"?" — Male":gender==="female"?" — Female":"");select.appendChild(option)});const saved=localStorage.getItem("jarvis_eleven_voice");if(saved){if(![...select.options].some(o=>o.value===saved)){const option=document.createElement("option");option.value=saved;option.textContent="Custom Voice ("+saved.slice(0,8)+"…)";select.appendChild(option)}select.value=saved}else{const firstMale=voices.find(v=>String(v.labels?.gender||"").toLowerCase()==="male");if(firstMale){select.value=firstMale.voice_id;localStorage.setItem("jarvis_eleven_voice",firstMale.voice_id)}}select.onchange=()=>localStorage.setItem("jarvis_eleven_voice",select.value);if(voices.length)addBubble("ElevenLabs की "+voices.length+" आवाज़ें मिल गईं।");else addBubble("Voice library खाली है; saved custom Voice ID उपलब्ध है तो उसे चुनें।")}
let elevenLoadId="";
window.onElevenVoicesLoaded=(id,raw)=>{if(id!==elevenLoadId)return;try{renderElevenVoices(JSON.parse(raw))}catch(e){if(!handleElevenAuthError(e.message))addBubble("ElevenLabs Voices लोड नहीं हुईं। फोन की Default Voice इस्तेमाल कर सकते हो।")}finally{elevenVoicesLoading=false;if($("loadElevenVoices"))$("loadElevenVoices").disabled=false}};
let elevenVoicesLoading=false;
if($("loadElevenVoices"))$("loadElevenVoices").onclick=async()=>{
 if(elevenVoicesLoading)return;
 if(!elevenKey){addBubble("पहले ElevenLabs API key डालकर सेव करें।");return}
 elevenVoicesLoading=true;$("loadElevenVoices").disabled=true;
 const finish=()=>{elevenVoicesLoading=false;$("loadElevenVoices").disabled=false};
 if(window.AndroidJarvis?.getElevenVoices){elevenLoadId="voices-"+(++elevenRequestCounter);AndroidJarvis.getElevenVoices(elevenKey,elevenLoadId);setTimeout(finish,16000);return}
 try{const res=await fetch("https://api.elevenlabs.io/v1/voices",{headers:{"xi-api-key":elevenKey}});const data=await res.json();if(!res.ok){const detail=data.detail?.message||data.detail?.status||"HTTP "+res.status;if(!handleElevenAuthError("HTTP "+res.status+" "+detail))throw new Error(detail);return}renderElevenVoices(data)}
 catch(e){if(!handleElevenAuthError(e.message))addBubble("ElevenLabs Voices लोड नहीं हुईं। फोन की Default Voice इस्तेमाल कर सकते हो。")}
 finally{finish()}
};

function extractElevenVoiceId(input){
 const raw=String(input||"").trim();if(!raw)return "";
 let candidate=raw;
 if(raw.toLowerCase().startsWith("http://")||raw.toLowerCase().startsWith("https://")){
  let u;try{u=new URL(raw)}catch(_){return ""}
  const host=u.hostname.toLowerCase();
  if(!(host==="elevenlabs.io"||host.endsWith(".elevenlabs.io")))return "";
  candidate=u.searchParams.get("voice_id")||u.searchParams.get("voiceId")||u.searchParams.get("voice_id")||"";
  if(!candidate){
   const parts=u.pathname.split("/").filter(Boolean);
   const keys=["voice","voices","text-to-speech"];
   for(let i=0;i<parts.length-1;i++){if(keys.includes(parts[i].toLowerCase())){candidate=parts[i+1];break}}
  }
 }
 candidate=String(candidate||"").trim().replace(/[?#].*$/,"");
 return /^[A-Za-z0-9_-]{10,64}$/.test(candidate)?candidate:"";
}
if($("useElevenVoiceLink"))$("useElevenVoiceLink").onclick=()=>{
 const id=extractElevenVoiceId($("elevenVoiceLink")?.value);
 if(!id){addBubble("यह ElevenLabs Voice URL/ID पहचान नहीं पाया। पूरा ElevenLabs voice link या Voice ID डालें।");return}
 const select=$("elevenVoice");
 if(![...select.options].some(o=>o.value===id)){const option=document.createElement("option");option.value=id;option.textContent="Custom Voice ("+id.slice(0,8)+"…)";select.appendChild(option)}
 select.value=id;localStorage.setItem("jarvis_eleven_voice",id);
 addBubble("Voice ID सेट हो गई। अब Online आवाज़ सुनें दबाकर जाँचें।");
};

if($("elevenVoice")){const savedElevenVoice=localStorage.getItem("jarvis_eleven_voice");if(savedElevenVoice){const option=document.createElement("option");option.value=savedElevenVoice;option.textContent="Saved Voice ("+savedElevenVoice.slice(0,8)+"…)";$("elevenVoice").appendChild(option);$("elevenVoice").value=savedElevenVoice}}
if($("elevenVoice"))$("elevenVoice").onchange=()=>localStorage.setItem("jarvis_eleven_voice",$("elevenVoice").value);
if($("defaultVoice"))$("defaultVoice").onchange=()=>{
 const name=$("defaultVoice").value;localStorage.setItem("jarvis_phone_voice",name);
 if(window.AndroidJarvis?.setDefaultVoice){const ok=AndroidJarvis.setDefaultVoice(name);if(!ok)addBubble("यह फोन की आवाज़ चुनी नहीं जा सकी।")}
};
if($("voiceLang")){const savedLang=localStorage.getItem("jarvis_voice_language")||"auto";$("voiceLang").value=savedLang;$("voiceLang").addEventListener("change",()=>{if(window.AndroidJarvis?.stopSpeech)AndroidJarvis.stopSpeech();const lang=$("voiceLang").value;localStorage.setItem("jarvis_voice_language",lang);const ok=window.AndroidJarvis?.setVoiceLanguage?.(lang);if(ok===false)addBubble("इस भाषा की फोन voice उपलब्ध नहीं है। Google Speech Services में भाषा डाउनलोड करें।");loadPhoneVoices();});}
if($("previewPhoneVoice"))$("previewPhoneVoice").onclick=()=>phoneSpeak("नमस्ते! मैं MY JARVIS हूँ। यह आपके फोन की Default Voice है।");
if($("usePhoneVoice"))$("usePhoneVoice").onclick=()=>{
 if($("elevenVoice"))$("elevenVoice").value="";
 localStorage.removeItem("jarvis_eleven_voice");
 if(window.AndroidJarvis?.stopSpeech)AndroidJarvis.stopSpeech();if(window.AndroidJarvis?.stopElevenLabs)AndroidJarvis.stopElevenLabs();
 addBubble("अब फोन की Default Voice इस्तेमाल होगी। Online Voice पर वापस जाने के लिए अपनी Online Voice चुनें।");
};
loadPhoneVoices();setTimeout(loadPhoneVoices,1000);

if($("previewElevenVoice"))$("previewElevenVoice").onclick=()=>{const sample="नमस्ते! मैं MY JARVIS हूँ। यह ElevenLabs आवाज़ का परीक्षण है।";if(!elevenKey||!$("elevenVoice")?.value){addBubble("पहले ElevenLabs API Key सेव करें और Voices लोड करके एक आवाज़ चुनें।");return}if(window.AndroidJarvis?.stopSpeech)AndroidJarvis.stopSpeech();speakEleven(sample).then(ok=>{if(!ok){addBubble("ElevenLabs टेस्ट असफल हुआ। फोन की आवाज़ से परीक्षण कर रहा हूँ।");phoneSpeak(sample)}else addBubble("ElevenLabs आवाज़ का परीक्षण सफल रहा।")});};



// Custom in-app branding: images are resized before local storage to avoid quota issues.
const BRAND_KEYS={logo:"my_jarvis_custom_logo_v1",icon:"my_jarvis_custom_icon_v1"};
function applyBranding(){
 const logoOn=localStorage.getItem("my_jarvis_logo_enabled")==="true";
 const iconOn=localStorage.getItem("my_jarvis_icon_enabled")==="true";
 const logo=localStorage.getItem(BRAND_KEYS.logo)||"";
 const icon=localStorage.getItem(BRAND_KEYS.icon)||"";
 const logoImage=$("customLogoDisplay"),brandTitle=$("defaultBrand");
 const iconImage=$("customIconDisplay"),orb=$("defaultOrb");
 if(logoImage){logoImage.src=logo;logoImage.hidden=!(logoOn&&logo);brandTitle.hidden=logoOn&&!!logo;}
 if(iconImage){iconImage.src=icon;iconImage.hidden=!(iconOn&&icon);orb.hidden=iconOn&&!!icon;}
 if($("logoEnabled"))$("logoEnabled").checked=logoOn;
 if($("iconEnabled"))$("iconEnabled").checked=iconOn;
}
function storeBrandImage(file,key){
 if(!file||!file.type.startsWith("image/")){addBubble("कृपया सही image file चुनें।");return}
 const reader=new FileReader();
 reader.onerror=()=>addBubble("Image पढ़ नहीं पाई। दूसरी image चुनें।");
 reader.onload=()=>{
  const image=new Image();
  image.onerror=()=>addBubble("यह image खुल नहीं पाई।");
  image.onload=()=>{
   const canvas=document.createElement("canvas"),max=512;
   const scale=Math.min(1,max/Math.max(image.width,image.height));
   canvas.width=Math.max(1,Math.round(image.width*scale));canvas.height=Math.max(1,Math.round(image.height*scale));
   const ctx=canvas.getContext("2d");ctx.drawImage(image,0,0,canvas.width,canvas.height);
   try{localStorage.setItem(key,canvas.toDataURL("image/webp",0.82));const enabledKey=key===BRAND_KEYS.logo?"my_jarvis_logo_enabled":"my_jarvis_icon_enabled";localStorage.setItem(enabledKey,"true");applyBranding();addBubble(key===BRAND_KEYS.logo?"Custom Logo बदल गया और सेव हो गया।":"Custom Icon बदल गया और सेव हो गया।")}
   catch(e){addBubble("Image सेव नहीं हुई। छोटी image चुनें या पुरानी image हटाएँ।")}
  };
  image.src=reader.result;
 };
 reader.readAsDataURL(file);
}
if($("logoEnabled"))$("logoEnabled").onchange=e=>{localStorage.setItem("my_jarvis_logo_enabled",String(e.target.checked));applyBranding()};
if($("iconEnabled"))$("iconEnabled").onchange=e=>{localStorage.setItem("my_jarvis_icon_enabled",String(e.target.checked));applyBranding()};
if($("logoPicker"))$("logoPicker").onchange=e=>{storeBrandImage(e.target.files?.[0],BRAND_KEYS.logo);e.target.value=""};
if($("iconPicker"))$("iconPicker").onchange=e=>{storeBrandImage(e.target.files?.[0],BRAND_KEYS.icon);e.target.value=""};
if($("clearLogo"))$("clearLogo").onclick=()=>{localStorage.removeItem(BRAND_KEYS.logo);localStorage.setItem("my_jarvis_logo_enabled","false");applyBranding();addBubble("Custom logo हट गया।")};
if($("clearIcon"))$("clearIcon").onclick=()=>{localStorage.removeItem(BRAND_KEYS.icon);localStorage.setItem("my_jarvis_icon_enabled","false");applyBranding();addBubble("Custom icon हट गया।")};
applyBranding();

window.onHomeShortcutResult=(ok,message)=>{if($("homeShortcutStatus"))$("homeShortcutStatus").textContent=message;addBubble(message)};
if($("addHomeShortcut"))$("addHomeShortcut").onclick=()=>{
 const customIcon=localStorage.getItem(BRAND_KEYS.icon);
 if(!customIcon){addBubble("पहले Custom Icon चुनकर सेव करें।");return}
 if(window.AndroidJarvis?.addHomeScreenShortcut)window.AndroidJarvis.addHomeScreenShortcut(customIcon);
 else addBubble("Home Screen shortcut बनाने के लिए Android app इस्तेमाल करें।");
};

const launcherIconSelect=$("launcherIcon");
if(launcherIconSelect){
 const savedLauncherIcon=localStorage.getItem("my_jarvis_launcher_icon")||"default";
 launcherIconSelect.value=savedLauncherIcon;
 $("applyLauncherIcon").onclick=()=>{
  const choice=launcherIconSelect.value;
  if(!window.AndroidJarvis?.setLauncherIcon){$("launcherIconStatus").textContent="यह सुविधा Android ऐप में उपलब्ध है।";return}
  const ok=AndroidJarvis.setLauncherIcon(choice);
  if(ok){localStorage.setItem("my_jarvis_launcher_icon",choice);$("launcherIconStatus").textContent="Icon बदलने का आदेश सफल हुआ। Home Screen refresh होने में थोड़ा समय लग सकता है।";addBubble("Home Screen का MY JARVIS icon बदल दिया गया।")}
  else $("launcherIconStatus").textContent="Icon नहीं बदल पाया। ऐप को दोबारा खोलकर कोशिश करें।";
 };
}

const themePicker=$("appTheme");
if(themePicker){
 const applyTheme=(name)=>{const allowed=["default","blue","purple","green","red","light"];const theme=allowed.includes(name)?name:"default";document.body.dataset.theme=theme==="default"?"":theme;themePicker.value=theme;localStorage.setItem("my_jarvis_theme_v1",theme);return theme};
 const savedTheme=localStorage.getItem("my_jarvis_theme_v1")||"default";
 applyTheme(savedTheme);
 $("applyTheme").onclick=()=>{const theme=applyTheme(themePicker.value);$("themeStatus").textContent="Theme लागू हो गई: "+themePicker.options[themePicker.selectedIndex].text;addBubble("App की theme बदल दी गई।")};
}

if($("enableAccessibility"))$("enableAccessibility").onclick=()=>{if(window.AndroidJarvis?.openAccessibilitySettings)AndroidJarvis.openAccessibilitySettings();else addBubble("यह सेटिंग Android ऐप में उपलब्ध है।")};
if($("checkAccessibility"))$("checkAccessibility").onclick=()=>{const enabled=!!window.AndroidJarvis?.isAccessibilityServiceEnabled?.();$("accessibilityStatus").textContent=enabled?"MY JARVIS Voice Accessibility चालू है। बोलें: स्क्रीन पढ़ो, वापस, होम, नीचे स्क्रॉल, या टैप + विकल्प का नाम।":"सेवा बंद है। Android Accessibility सेटिंग खोलें और MY JARVIS Voice Accessibility को ON करें।";addBubble($("accessibilityStatus").textContent)};
