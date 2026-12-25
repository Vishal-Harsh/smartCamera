'use strict';
// Options keep their original identifiers when their visible labels change.
const hiText={
 'Projects on this device':'इस डिवाइस पर प्रोजेक्ट','Save new':'नया सहेजें','Open project':'प्रोजेक्ट खोलें','Update':'बदलाव सहेजें',
 'Each project keeps one still, its edits and LUT here. Export a copy before clearing app data.':'हर प्रोजेक्ट में एक फ़ोटो, उसके बदलाव और LUT रहते हैं। ऐप का डेटा साफ़ करने से पहले कॉपी निर्यात करें।',
 'All looks':'सभी फ़िल्टर','Cinema':'सिनेमा','Film':'फ़िल्म','Experimental':'प्रयोग','Favourites':'पसंदीदा','Shuffle':'कोई भी',
 'Scan to PDF':'PDF स्कैन','Stitch panorama':'पैनोरमा जोड़ें','Panorama settings':'पैनोरमा सेटिंग','Frames':'फ़्रेम','Overlap':'ओवरलैप','Auto':'स्वचालित',
 'Import matching horizontal shots from left to right. Keep the camera level. Stitch uses the last frames in the strip.':'बाएँ से दाएँ क्रम में समान आकार की फ़ोटो चुनें। कैमरा सीधा रखें। पट्टी की अंतिम फ़ोटो जोड़ी जाएँगी।',
 'Auto light':'रोशनी सुधारें','Rotate':'घुमाएँ','Mirror':'पलटें','Crop':'अनुपात','Source':'मूल',
 'Light':'रोशनी','Exposure':'एक्सपोज़र','Contrast':'कंट्रास्ट','Shadows':'छाया','Highlights':'उजले भाग','Whites':'सफ़ेद','Blacks':'काले भाग','Mid curve':'मध्यम टोन','Top gradient':'ऊपरी रोशनी',
 'Colour':'रंग','Temperature':'गर्माहट','Tint':'रंगत','Saturation':'रंग की गहराई','Vibrance':'चमक','Hue':'वर्ण','Red curve':'लाल कर्व','Green curve':'हरा कर्व','Blue curve':'नीला कर्व','Skin warmth':'त्वचा की गर्माहट',
 'HSL bands':'रंग समूह','Red saturation':'लाल गहराई','Green saturation':'हरी गहराई','Blue saturation':'नीली गहराई','Red light':'लाल रोशनी','Green light':'हरी रोशनी','Blue light':'नीली रोशनी',
 'Detail':'बारीकी','Sharpen':'तीखापन','Denoise':'शोर घटाएँ','Grain':'दाने','Vignette':'गहरे किनारे','Bloom':'आभा','Halation':'लाल आभा',
 'Portrait':'पोर्ट्रेट','Blur outside':'बाहर धुंधलापन','Light subject':'विषय पर रोशनी','Radius':'त्रिज्या','Feather':'नरम किनारे','Geometry':'आकार','Straighten':'सीधा करें','Perspective':'परिप्रेक्ष्य','Distortion':'विकृति','Zoom':'ज़ूम',
 'Retouch':'सुधार','Soft clone brush':'सॉफ्ट क्लोन ब्रश','Clear spots':'निशान हटाएँ',
 'Tap a source, then tap the destination. Use Undo to remove a spot. Brush positions follow the output crop. Clear them before switching photos.':'पहले नमूने की जगह और फिर दाग पर टैप करें। पिछला बदलाव हटाने के लिए पूर्ववत करें। फ़ोटो बदलने से पहले निशान हटाएँ।',
 'Tap the picture to position the portrait mask, Colour Hunter sample or zoom centre. The portrait mask is circular.':'पोर्ट्रेट मास्क, रंग या ज़ूम का केंद्र चुनने के लिए तस्वीर पर टैप करें। मास्क गोल है।',
 'Viewfinder':'व्यूफ़ाइंडर','Monitor':'मॉनिटर','Off':'बंद','Waveform':'वेवफ़ॉर्म','Vectorscope':'वेक्टरस्कोप','False colour':'एक्सपोज़र रंग','Thirds':'ग्रिड','Zebras':'ज़ेब्रा','Peaking':'फ़ोकस संकेत','Level':'समतल','Auto on steady':'स्थिर होने पर फ़ोटो','Rewind':'रीवाइंड',
 'Monitors stay out of exports. False colour marks dark areas in purple and near-white areas in red.':'संकेत सहेजी गई फ़ोटो में नहीं आएँगे। बैंगनी भाग बहुत गहरे और लाल भाग बहुत उजले हैं।',
 'Delay':'टाइमर','Rear':'पीछे','Front':'सामने','Request':'रिज़ॉल्यूशन','Switch lens':'लेंस बदलें','Hardware controls':'कैमरा नियंत्रण','Performance':'प्रदर्शन',
 'Start the camera to detect manual controls.':'मैनुअल नियंत्रण देखने के लिए कैमरा शुरू करें।','No active stream':'कैमरा बंद है।',
 'Stack photographs':'फ़ोटो मिलाएँ','Import related frames together, or take a burst. Use a steady camera. Stack inputs use up to 1280 px. Drizzle uses 960 px inputs.':'एक ही दृश्य की फ़ोटो चुनें या बर्स्ट लें। कैमरा स्थिर रखें। फ़्रेम की सीमा 1280 और ड्रिज़ल की 960 पिक्सेल है।',
 'Best':'सर्वश्रेष्ठ','Clean':'शोर घटाएँ','Night':'रात','Star trails':'तारों की लकीरें','Astro':'तारों का आकाश','Glass':'प्रतिबिंब घटाएँ','Fusion':'एक्सपोज़र मिलाएँ','Focus':'फ़ोकस','Erase':'हटाएँ','Ghost':'घोस्ट','Trails':'रोशनी की लकीरें','Burst ×5':'बर्स्ट ×5','Stack':'मिलाएँ',
 'Open rewind buffer':'पिछले फ़्रेम देखें','Cinematic':'सिनेमैटिक','Wide crop · exposure ramp · soft focus':'चौड़ा फ़्रेम · बदलती रोशनी · नरम फ़ोकस','Living photograph':'चलती तस्वीर',
 'Tap to move a simulated focus mask over 1.2 seconds. Turn patch tracking off for smooth transitions. Film with the Video button.':'फ़ोकस मास्क को खिसकाने के लिए टैप करें। सहज बदलाव के लिए ट्रैकिंग बंद रखें। वीडियो बटन से रिकॉर्ड करें।',
 'Import a video or start the camera. Tap to centre a moving circle. Freeze the rest, then record a clip.':'वीडियो खोलें या कैमरा चालू करें। चलने वाला भाग चुनें, बाकी रोकें और रिकॉर्ड करें।',
 'Freeze outside':'बाहर रोकें','Unfreeze':'फिर चलाएँ','Play / pause':'चलाएँ / रोकें','Motion radius':'चलने की सीमा','Track tapped patch':'चुने भाग का पीछा करें','Stabilize · 12% crop':'स्थिरीकरण · 12% कटाई',
 'Tap a textured detail to follow it with the motion or portrait mask. Tracking may drift. Stabilization compensates for small translations.':'गतिशील या पोर्ट्रेट मास्क के लिए स्पष्ट बनावट पर टैप करें। ट्रैकिंग खिसक सकती है। स्थिरीकरण छोटे झटके कम करता है।',
 'Recording':'रिकॉर्डिंग','Include microphone':'माइक्रोफ़ोन जोड़ें','Max edge':'अधिकतम आकार','Frame rate':'फ़्रेम दर','Bitrate':'बिटरेट','Clip speed':'गति','Interval':'अंतराल','seconds':'सेकंड','Start interval photos':'अंतराल फ़ोटो शुरू करें','Stop interval':'अंतराल रोकें','Film from strip':'फ़ोटो से फ़िल्म',
 'Video recovery':'वीडियो वापस पाएँ','Keep a local recording backup':'रिकॉर्डिंग बैकअप रखें','Export backup':'बैकअप सहेजें','Delete backup':'बैकअप हटाएँ',
 'Optional. Saves video chunks on this device, including audio if enabled. A new protected recording replaces the previous backup. Interrupted clips may be incomplete.':'वैकल्पिक। वीडियो और चुनी हुई आवाज़ इस डिवाइस पर रहेंगी। नई रिकॉर्डिंग पुराने बैकअप को बदलेगी। रुकी रिकॉर्डिंग अधूरी हो सकती है।',
 'Local draft':'ड्राफ़्ट','Save draft':'ड्राफ़्ट रखें','Restore':'वापस पाएँ','Forget':'हटाएँ',
 'Save one still with its edits and LUT on this device. A new draft replaces the last one. Export for a permanent copy.':'एक फ़ोटो, बदलाव और LUT इस डिवाइस पर रखें। नया ड्राफ़्ट पुराने को बदलेगा। स्थायी प्रति के लिए निर्यात करें।',
 'Colour lab':'रंग प्रयोगशाला','Match reference':'रंग मिलाएँ','Import LUT':'LUT खोलें','Clear match & LUT':'मिलान और LUT हटाएँ','Export LUT':'LUT सहेजें','Personal colour':'निजी रंग','Grey card':'ग्रे कार्ड','My style':'मेरी शैली',
 'Local recipes':'मेरे प्रीसेट','Save':'सहेजें','Apply':'लगाएँ','Delete':'हटाएँ','Save JSON':'JSON सहेजें','Load JSON':'JSON खोलें','Export':'निर्यात','Format':'फ़ॉर्मैट','Quality':'गुणवत्ता','Source + grade ZIP':'मूल और संपादित ZIP','Export strip as ZIP':'पट्टी का ZIP','Clear strip':'पट्टी हटाएँ',
 'Recipes store adjustments. Import external LUTs separately.':'प्रीसेट में बदलाव सहेजे जाते हैं। बाहरी LUT अलग से खोलें।',
 'Strip photos are held in memory for this session. Export them before closing. Images are resized to a maximum of 4096 px per side and 10 MP on import.':'पट्टी की फ़ोटो इसी सत्र में रहेंगी। बंद करने से पहले निर्यात करें। आयात सीमा 4096 पिक्सेल और 10 मेगापिक्सेल है।',
 '↶ Undo':'↶ पूर्ववत','↷ Redo':'↷ दोहराएँ','Reset':'रीसेट','Page scanner':'पेज स्कैनर','Close':'बंद करें','Detect':'पहचानें','Full page':'पूरा पन्ना','Grey':'धूसर','Ink':'स्याही','Add page':'पन्ना जोड़ें','Remove last':'आखिरी हटाएँ','Save PDF':'PDF सहेजें','Clear all pages':'सभी पन्ने हटाएँ'
};
const originalLabels=new WeakMap();
function translateControls(){
 if(!document.createTreeWalker)return;
 const first=document.querySelectorAll('option');
 for(const opt of first)if(!opt.hasAttribute('value'))opt.value=opt.textContent;
 const walk=document.createTreeWalker(document.body,4);
 for(let n=walk.nextNode();n;n=walk.nextNode()){
  if(n.parentElement.closest('script,style,nav,#actions,header,#recipes,#presets,#tip,#status'))continue;
  const raw=originalLabels.get(n)||n.nodeValue,k=raw.trim();
  if(!Object.hasOwn(hiText,k))continue;
  originalLabels.set(n,raw);n.nodeValue=lang?raw.replace(k,hiText[k]):raw;
 }
 $('title').placeholder=lang?'प्रीसेट नाम':'Recipe name';
 $('projectName').placeholder=lang?'प्रोजेक्ट का नाम':'Project name';
}
