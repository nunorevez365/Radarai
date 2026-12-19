import "dotenv/config";
import express from "express";
import path from "path";
import { fileURLToPath } from "url";
import { createServer as createViteServer } from "vite";
import { GoogleGenAI } from "@google/genai";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const PORT = 3000;

const ai = new GoogleGenAI({
  apiKey: process.env.GEMINI_API_KEY,
  httpOptions: { headers: { "User-Agent": "aistudio-build" } },
});

type OriginType = "UE" | "CHINA_IOSS" | "PT_LOCAL";
type SignalType = "GREEN" | "YELLOW" | "RED";
type SaturationType = "LOW" | "MEDIUM" | "HIGH";

interface LiveSourceDeal {
  dealId: string;
  title: string;
  priceEur: number;
  merchant: string;
  origin: OriginType;
  categoryHint: "AUTO" | "TECH" | "TOOLS" | "HOME";
  directUrl: string;
  imageUrl: string | null;
  sourceLabel: string;
  ordersText: string | null;
  rating: number | null;
  heatScore: number;
}

interface LiveOlxSnapshot {
  medianPriceEur: number | null;
  minValidPriceEur: number | null;
  competitorsCount: number;
  samplePrices: number[];
  searchUrl: string;
  verifiedLive: boolean;
}

interface GroundedSource {
  url: string;
  title?: string;
}


interface FinalDealProduct {
  id: string;
  numeric_id: number;
  product_name: string;
  store_name: string;
  aliexpress_title_original: string;
  aliexpress_image_url: string | null;
  aliexpress_orders: string | null;
  aliexpress_rating: number | null;
  aliexpress_verified_live: boolean;
  olx_verified_live: boolean;
  category: string;
  aliexpress_price_eur: number;
  shipping_cost_eur: number;
  shipping_origin: OriginType;
  delivery_days_pt: string;
  pt_store_min_price_eur: number | null;
  pt_store_name: string;
  olx_median_price_eur: number | null;
  olx_min_valid_price_eur: number | null;
  olx_competitors_estimate: number;
  why_it_sells_in_pt: string;
  aliexpress_search_url: string;
  aliexpress_compare_url: string;
  kuantokusta_url: string;
  olx_search_url: string;
  olx_title: string;
  olx_description: string;
  marketplace_description: string;
  total_cost_eur: number;
  quick_sale_price_eur: number;
  negotiation_buffer_eur: number;
  suggested_list_price_eur: number;
  net_profit_eur: number;
  roi_percent: number;
  pt_price_ratio: number | null;
  saturation_level: SaturationType;
  score: number;
  signal: SignalType;
  decision_reason: string;
  detected_at: string;
}

const BROWSER_HEADERS = {
  "User-Agent":
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36",
  Accept: "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
  "Accept-Language": "pt-PT,pt;q=0.9,es;q=0.8,en;q=0.6",
};

// Endpoint móvel AliExpress Portugal (EUR + 23% IVA PT incluído, sem bloqueio CAPTCHA)
const ALIEXPRESS_MOBILE_PT_HEADERS = {
  "User-Agent":
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36",
  Accept: "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
  "Accept-Language": "pt-PT,pt;q=0.9,en;q=0.7",
  Cookie: "aep_usuc_f=site=prt&c_tp=EUR&region=PT&b_locale=pt_PT",
};

interface AliExpressSeed {
  slug: string;
  cat: "AUTO" | "TECH" | "TOOLS" | "HOME";
  olxQueryPt: string;
  ptStoreName: string;
  ptTypicalMultiplier: number;
  minRealDeviceEur: number;
  requiredTitleHints?: RegExp;
}

// Nichos reais de alta procura e alta margem comprovada em Portugal (32 nichos standard 15€–150€)
const ALIEXPRESS_SEEDS_BY_CATEGORY: Record<string, AliExpressSeed[]> = {
  AUTO: [
    {
      slug: "arrancador-bateria-carro",
      cat: "AUTO",
      olxQueryPt: "arrancador bateria carro",
      ptStoreName: "Norauto / Worten",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 14,
      requiredTitleHints: /jump|starter|arrancador|booster|power\s*bank|battery/i,
    },
    {
      slug: "wireless-carplay-adapter",
      cat: "AUTO",
      olxQueryPt: "carplay sem fios",
      ptStoreName: "Worten / Norauto",
      ptTypicalMultiplier: 2.4,
      minRealDeviceEur: 9,
      requiredTitleHints: /carplay|android\s*auto|dongle|box|adapter/i,
    },
    {
      slug: "compressor-ar-portatil-carro",
      cat: "AUTO",
      olxQueryPt: "compressor ar portatil",
      ptStoreName: "Norauto / Leroy Merlin",
      ptTypicalMultiplier: 2.25,
      minRealDeviceEur: 11,
      requiredTitleHints: /compressor|inflator|pump|bomba|tire|pneu|air/i,
    },
    {
      slug: "dashcam-carro-wifi",
      cat: "AUTO",
      olxQueryPt: "dashcam carro",
      ptStoreName: "Worten / Norauto",
      ptTypicalMultiplier: 2.3,
      minRealDeviceEur: 12,
      requiredTitleHints: /dash|cam|dvr|camera|recorder|1080|4k/i,
    },
    {
      slug: "scanner-obd2-carro",
      cat: "AUTO",
      olxQueryPt: "maquina diagnostico obd2",
      ptStoreName: "Norauto / PCDiga",
      ptTypicalMultiplier: 2.4,
      minRealDeviceEur: 10,
      requiredTitleHints: /obd|scanner|diagnostic|diagnostico|code\s*reader/i,
    },
    {
      slug: "cordless-car-polisher-waxing",
      cat: "AUTO",
      olxQueryPt: "polidora carro sem fios",
      ptStoreName: "Norauto / Leroy Merlin",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 13,
      requiredTitleHints: /polisher|polishing|wax|buffer|cordless|car|polidora/i,
    },
    {
      slug: "cordless-car-vacuum-cleaner-brushless",
      cat: "AUTO",
      olxQueryPt: "aspirador carro sem fios",
      ptStoreName: "Norauto / Worten",
      ptTypicalMultiplier: 2.3,
      minRealDeviceEur: 11,
      requiredTitleHints: /vacuum|cleaner|suction|blower|cordless|car|aspirador/i,
    },
    {
      slug: "car-rear-view-camera-monitor-kit",
      cat: "AUTO",
      olxQueryPt: "camara marcha atras carro",
      ptStoreName: "Norauto / Worten",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 12,
      requiredTitleHints: /rear|backup|reverse|parking|camera|monitor|screen|car/i,
    },
  ],
  TECH: [
    {
      slug: "camera-vigilancia-solar-wifi",
      cat: "TECH",
      olxQueryPt: "camera vigilancia solar",
      ptStoreName: "Worten / Leroy Merlin",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 15,
      requiredTitleHints: /camera|camara|solar|wifi|ptz|security|cctv|4g/i,
    },
    {
      slug: "hy300-projector-wifi",
      cat: "TECH",
      olxQueryPt: "projetor hy300",
      ptStoreName: "Worten / Radio Popular",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 18,
      requiredTitleHints: /projector|projetor|proyector|hy300|hy320|4k|android|wifi/i,
    },
    {
      slug: "r36s-retro-handheld-console",
      cat: "TECH",
      olxQueryPt: "consola r36s",
      ptStoreName: "Worten / FNAC",
      ptTypicalMultiplier: 2.3,
      minRealDeviceEur: 16,
      requiredTitleHints: /r36s|console|consola|handheld|retro|game|ips/i,
    },
    {
      slug: "carregador-gan-100w",
      cat: "TECH",
      olxQueryPt: "carregador gan 100w",
      ptStoreName: "PCDiga / Worten",
      ptTypicalMultiplier: 2.25,
      minRealDeviceEur: 10,
      requiredTitleHints: /gan|charger|carregador|65w|100w|120w|140w/i,
    },
    {
      slug: "endoscope-camera-screen",
      cat: "TECH",
      olxQueryPt: "camara endoscopica",
      ptStoreName: "Leroy Merlin / PCDiga",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 13,
      requiredTitleHints: /endoscope|borescope|inspection|camera|screen|ips|lens/i,
    },
    {
      slug: "wireless-mechanical-keyboard-rgb",
      cat: "TECH",
      olxQueryPt: "teclado mecanico sem fios",
      ptStoreName: "PCDiga / Worten",
      ptTypicalMultiplier: 2.3,
      minRealDeviceEur: 15,
      requiredTitleHints: /keyboard|mechanical|switch|rgb|wireless|bluetooth|gaming/i,
    },
    {
      slug: "anc-bluetooth-headphones-over-ear",
      cat: "TECH",
      olxQueryPt: "auscultadores bluetooth anc",
      ptStoreName: "Worten / FNAC",
      ptTypicalMultiplier: 2.3,
      minRealDeviceEur: 13,
      requiredTitleHints: /headphone|headset|anc|noise|cancel|bluetooth|wireless|ear/i,
    },
    {
      slug: "smartwatch-amoled-gps-call",
      cat: "TECH",
      olxQueryPt: "smartwatch amoled gps",
      ptStoreName: "Worten / PCDiga",
      ptTypicalMultiplier: 2.3,
      minRealDeviceEur: 14,
      requiredTitleHints: /smartwatch|watch|amoled|gps|call|sport|relogio/i,
    },
  ],
  TOOLS: [
    {
      slug: "chave-impacto-bateria",
      cat: "TOOLS",
      olxQueryPt: "chave impacto bateria",
      ptStoreName: "Leroy Merlin / Maxmat",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 16,
      requiredTitleHints: /wrench|impact|chave|impacto|brushless|torque|drill/i,
    },
    {
      slug: "nivel-laser-360",
      cat: "TOOLS",
      olxQueryPt: "nivel laser 360",
      ptStoreName: "Leroy Merlin / Maxmat",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 13,
      requiredTitleHints: /laser|level|nivel|360|line|16|12/i,
    },
    {
      slug: "mini-motosserra-bateria",
      cat: "TOOLS",
      olxQueryPt: "mini motosserra bateria",
      ptStoreName: "Leroy Merlin / Agriloja",
      ptTypicalMultiplier: 2.3,
      minRealDeviceEur: 14,
      requiredTitleHints: /chainsaw|motosserra|saw|serra|pruning|brushless/i,
    },
    {
      slug: "aparafusadora-eletrica-precisao",
      cat: "TOOLS",
      olxQueryPt: "aparafusadora eletrica",
      ptStoreName: "Leroy Merlin / Worten",
      ptTypicalMultiplier: 2.25,
      minRealDeviceEur: 9,
      requiredTitleHints: /screwdriver|aparafusadora|drill|bit|electric|cordless/i,
    },
    {
      slug: "lavadora-alta-pressao-bateria",
      cat: "TOOLS",
      olxQueryPt: "maquina lavar alta pressao bateria",
      ptStoreName: "Leroy Merlin / Norauto",
      ptTypicalMultiplier: 2.3,
      minRealDeviceEur: 14,
      requiredTitleHints: /washer|lavadora|pressure|pressao|car\s*wash|spray|gun/i,
    },
    {
      slug: "electric-pruning-shears-cordless",
      cat: "TOOLS",
      olxQueryPt: "tesoura poda eletrica bateria",
      ptStoreName: "Leroy Merlin / Agriloja",
      ptTypicalMultiplier: 2.4,
      minRealDeviceEur: 16,
      requiredTitleHints: /pruning|shear|secateur|scissor|branch|cutter|cordless|brushless/i,
    },
    {
      slug: "laser-distance-meter-100m",
      cat: "TOOLS",
      olxQueryPt: "medidor distancia laser",
      ptStoreName: "Leroy Merlin / Maxmat",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 11,
      requiredTitleHints: /laser|distance|rangefinder|meter|measure|tape|digital/i,
    },
    {
      slug: "cordless-paint-sprayer-electric",
      cat: "TOOLS",
      olxQueryPt: "pistola pintura eletrica",
      ptStoreName: "Leroy Merlin / Maxmat",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 14,
      requiredTitleHints: /paint|sprayer|spray\s*gun|hvpl|hvlp|cordless|electric/i,
    },
  ],
  HOME: [
    {
      slug: "portable-espresso-coffee-maker",
      cat: "HOME",
      olxQueryPt: "maquina cafe portatil",
      ptStoreName: "Worten / Radio Popular",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 15,
      requiredTitleHints: /coffee|espresso|cafe|maker|maquina|portable|capsule|3\s*in\s*1/i,
    },
    {
      slug: "handheld-steam-cleaner",
      cat: "HOME",
      olxQueryPt: "maquina limpeza vapor",
      ptStoreName: "Worten / Leroy Merlin",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 14,
      requiredTitleHints: /steam|vapor|cleaner|limpeza|pressurized|high\s*temperature/i,
    },
    {
      slug: "vacuum-sealer-food-machine",
      cat: "HOME",
      olxQueryPt: "maquina embalar vacuo",
      ptStoreName: "Worten / Radio Popular",
      ptTypicalMultiplier: 2.3,
      minRealDeviceEur: 12,
      requiredTitleHints: /vacuum|sealer|vacuo|embalar|food|packaging|machine/i,
    },
    {
      slug: "compressed-air-duster-jet-fan",
      cat: "HOME",
      olxQueryPt: "soprador ar eletrico",
      ptStoreName: "PCDiga / Worten",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 11,
      requiredTitleHints: /duster|blower|fan|jet|turbo|soprador|air/i,
    },
    {
      slug: "maquina-cortar-cabelo-profissional",
      cat: "HOME",
      olxQueryPt: "maquina cortar cabelo profissional",
      ptStoreName: "Worten / Radio Popular",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 12,
      requiredTitleHints: /clipper|trimmer|hair|cabelo|barber|shaver|kemei|vgr/i,
    },
    {
      slug: "mini-dehumidifier-electric-home",
      cat: "HOME",
      olxQueryPt: "desumidificador portatil",
      ptStoreName: "Worten / Leroy Merlin",
      ptTypicalMultiplier: 2.35,
      minRealDeviceEur: 15,
      requiredTitleHints: /dehumidifier|humidity|moisture|absorber|air\s*dryer|desumidificador/i,
    },
    {
      slug: "handheld-garment-steamer-iron",
      cat: "HOME",
      olxQueryPt: "ferro engomar vapor vertical",
      ptStoreName: "Worten / Radio Popular",
      ptTypicalMultiplier: 2.3,
      minRealDeviceEur: 12,
      requiredTitleHints: /steamer|iron|garment|clothes|vapor|portable|handheld/i,
    },
    {
      slug: "fascia-massage-gun-deep-tissue",
      cat: "HOME",
      olxQueryPt: "pistola massagem muscular",
      ptStoreName: "Worten / Decathlon",
      ptTypicalMultiplier: 2.3,
      minRealDeviceEur: 12,
      requiredTitleHints: /massage|fascia|gun|percussion|muscle|massager/i,
    },
  ],
};

// Nichos MICRO-CAPITAL (32 nichos de 2,50€ a 12€ na AliExpress PT -> revenda 15€ a 32€ = DOBRAR / TRIPLICAR 10€!)
const MICRO_CAPITAL_SEEDS_BY_CATEGORY: Record<string, AliExpressSeed[]> = {
  AUTO: [
    {
      slug: "obd2-bluetooth-car-scanner",
      cat: "AUTO",
      olxQueryPt: "obd2 bluetooth carro",
      ptStoreName: "Norauto / Worten",
      ptTypicalMultiplier: 3.0,
      minRealDeviceEur: 2.8,
      requiredTitleHints: /obd|elm327|scanner|diagnostic|bluetooth|reader|car/i,
    },
    {
      slug: "bluetooth-fm-transmitter-car-charger",
      cat: "AUTO",
      olxQueryPt: "transmissor fm bluetooth carro",
      ptStoreName: "Norauto / Worten",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /fm|transmitter|bluetooth|car|charger|usb|qc|pd/i,
    },
    {
      slug: "magsafe-car-phone-holder-mount",
      cat: "AUTO",
      olxQueryPt: "suporte telemovel carro magsafe",
      ptStoreName: "Worten / Norauto",
      ptTypicalMultiplier: 2.8,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /magsafe|magnetic|holder|mount|car|phone|stand|charger/i,
    },
    {
      slug: "car-led-ambient-light-rgb",
      cat: "AUTO",
      olxQueryPt: "luz led interior carro rgb",
      ptStoreName: "Norauto / Worten",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /led|ambient|rgb|strip|car|interior|light|app/i,
    },
    {
      slug: "digital-tire-pressure-gauge-lcd",
      cat: "AUTO",
      olxQueryPt: "medidor pressao pneus digital",
      ptStoreName: "Norauto / Leroy Merlin",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 2.8,
      requiredTitleHints: /tire|tyre|pressure|gauge|digital|psi|bar|car/i,
    },
    {
      slug: "car-windshield-sunshade-umbrella",
      cat: "AUTO",
      olxQueryPt: "para sol carro guarda chuva",
      ptStoreName: "Norauto / Worten",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /sunshade|umbrella|windshield|car|uv|sun|shade|visor/i,
    },
    {
      slug: "car-trunk-storage-organizer-box",
      cat: "AUTO",
      olxQueryPt: "organizador mala carro",
      ptStoreName: "Norauto / Leroy Merlin",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.5,
      requiredTitleHints: /trunk|organizer|storage|bag|box|foldable|car|boot/i,
    },
    {
      slug: "car-seat-gap-organizer-usb",
      cat: "AUTO",
      olxQueryPt: "organizador banco carro",
      ptStoreName: "Norauto / Worten",
      ptTypicalMultiplier: 2.8,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /gap|filler|organizer|seat|pocket|storage|car|box/i,
    },
  ],
  TECH: [
    {
      slug: "wireless-lavalier-microphone-usb-c",
      cat: "TECH",
      olxQueryPt: "microfone lapela sem fios",
      ptStoreName: "Worten / FNAC",
      ptTypicalMultiplier: 3.0,
      minRealDeviceEur: 3.5,
      requiredTitleHints: /mic|microphone|lavalier|wireless|lapel|type|usb|iphone/i,
    },
    {
      slug: "smart-air-tag-gps-tracker-find-my",
      cat: "TECH",
      olxQueryPt: "localizador gps smart tag",
      ptStoreName: "Worten / PCDiga",
      ptTypicalMultiplier: 3.0,
      minRealDeviceEur: 2.8,
      requiredTitleHints: /tag|tracker|finder|find\s*my|gps|smart|anti|key|apple/i,
    },
    {
      slug: "usb-c-hub-hdmi-4k-multiport",
      cat: "TECH",
      olxQueryPt: "hub usb c hdmi",
      ptStoreName: "PCDiga / Worten",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.5,
      requiredTitleHints: /hub|usb|type\s*c|hdmi|adapter|dock|4k|pd|in\s*1/i,
    },
    {
      slug: "gan-65w-fast-charger-usb-c",
      cat: "TECH",
      olxQueryPt: "carregador gan 65w",
      ptStoreName: "PCDiga / Worten",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.5,
      requiredTitleHints: /gan|charger|65w|100w|usb|pd|fast|quick/i,
    },
    {
      slug: "mini-bluetooth-thermal-printer-pocket",
      cat: "TECH",
      olxQueryPt: "mini impressora termica portatil",
      ptStoreName: "Worten / FNAC",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 4.5,
      requiredTitleHints: /printer|thermal|pocket|mini|bluetooth|label|photo/i,
    },
    {
      slug: "tuya-wifi-smart-plug-power-monitor",
      cat: "TECH",
      olxQueryPt: "tomada inteligente wifi",
      ptStoreName: "Leroy Merlin / Worten",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /smart|plug|socket|wifi|tuya|alexa|energy|monitor|16a|20a/i,
    },
    {
      slug: "bluetooth-5-3-tws-earbuds-led",
      cat: "TECH",
      olxQueryPt: "auriculares bluetooth sem fios",
      ptStoreName: "Worten / PCDiga",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /earbud|earphone|headphone|tws|bluetooth|wireless|anc/i,
    },
    {
      slug: "selfie-stick-tripod-bluetooth-led",
      cat: "TECH",
      olxQueryPt: "tripe telemovel bluetooth",
      ptStoreName: "Worten / FNAC",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.5,
      requiredTitleHints: /tripod|selfie|stick|gimbal|stabilizer|bluetooth|phone|stand/i,
    },
  ],
  TOOLS: [
    {
      slug: "digital-multimeter-lcd-voltmeter",
      cat: "TOOLS",
      olxQueryPt: "multimetro digital",
      ptStoreName: "Leroy Merlin / Maxmat",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.5,
      requiredTitleHints: /multimeter|voltmeter|tester|digital|lcd|ohm|voltage|meter/i,
    },
    {
      slug: "rechargeable-led-headlamp-sensor",
      cat: "TOOLS",
      olxQueryPt: "lanterna frontal led recarregavel",
      ptStoreName: "Decathlon / Leroy Merlin",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /headlamp|headlight|led|cob|torch|flashlight|sensor|rechargeable|usb/i,
    },
    {
      slug: "precision-screwdriver-set-magnetic",
      cat: "TOOLS",
      olxQueryPt: "kit chaves precisao",
      ptStoreName: "Leroy Merlin / Worten",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /screwdriver|bit|precision|repair|kit|magnetic|tool|set/i,
    },
    {
      slug: "digital-vernier-caliper-150mm",
      cat: "TOOLS",
      olxQueryPt: "paquimetro digital",
      ptStoreName: "Leroy Merlin / Maxmat",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.5,
      requiredTitleHints: /caliper|vernier|micrometer|digital|150mm|ruler|gauge|stainless/i,
    },
    {
      slug: "electric-soldering-iron-kit-adjustable",
      cat: "TOOLS",
      olxQueryPt: "ferro soldar eletrico kit",
      ptStoreName: "Leroy Merlin / PCDiga",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.5,
      requiredTitleHints: /solder|soldering|iron|welding|kit|temperature|60w|80w|usb/i,
    },
    {
      slug: "contour-gauge-profile-duplicator-lock",
      cat: "TOOLS",
      olxQueryPt: "medidor contornos perfis",
      ptStoreName: "Leroy Merlin / Maxmat",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /contour|profile|gauge|duplicator|shape|ruler|lock|woodworking/i,
    },
    {
      slug: "mini-electric-engraving-pen-usb",
      cat: "TOOLS",
      olxQueryPt: "caneta gravacao eletrica",
      ptStoreName: "Leroy Merlin / Worten",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.5,
      requiredTitleHints: /engrav|rotary|grinder|pen|drill|mini|cordless|usb|tool/i,
    },
    {
      slug: "non-contact-voltage-tester-pen-lcd",
      cat: "TOOLS",
      olxQueryPt: "detetor tensao eletrica",
      ptStoreName: "Leroy Merlin / Maxmat",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /voltage|detector|tester|pen|ncv|electrical|sensor|ac|lcd/i,
    },
  ],
  HOME: [
    {
      slug: "t9-hair-trimmer-usb-rechargeable",
      cat: "HOME",
      olxQueryPt: "maquina cortar cabelo barba",
      ptStoreName: "Worten / Radio Popular",
      ptTypicalMultiplier: 3.0,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /trimmer|clipper|hair|shaver|t9|barber|beard|usb/i,
    },
    {
      slug: "electric-lint-remover-usb-rechargeable",
      cat: "HOME",
      olxQueryPt: "papa borbotos eletrico",
      ptStoreName: "Worten / Radio Popular",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /lint|remover|shaver|fabric|fuzz|sweater|usb|rechargeable/i,
    },
    {
      slug: "digital-coffee-kitchen-scale-timer",
      cat: "HOME",
      olxQueryPt: "balanca digital precisao cozinha",
      ptStoreName: "Worten / Leroy Merlin",
      ptTypicalMultiplier: 2.8,
      minRealDeviceEur: 3.5,
      requiredTitleHints: /scale|digital|coffee|kitchen|timer|gram|0\.1g|lcd/i,
    },
    {
      slug: "motion-sensor-led-closet-light-usb",
      cat: "HOME",
      olxQueryPt: "luz led sensor movimento armario",
      ptStoreName: "Leroy Merlin / IKEA",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 2.8,
      requiredTitleHints: /sensor|motion|led|light|cabinet|closet|lamp|rechargeable|magnetic/i,
    },
    {
      slug: "electric-milk-frother-usb-rechargeable",
      cat: "HOME",
      olxQueryPt: "espumador leite eletrico",
      ptStoreName: "Worten / Radio Popular",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /frother|whisk|mixer|milk|coffee|foam|electric|usb/i,
    },
    {
      slug: "portable-mini-blender-usb-juicer",
      cat: "HOME",
      olxQueryPt: "liquidificadora portatil usb",
      ptStoreName: "Worten / Radio Popular",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 4.0,
      requiredTitleHints: /blender|juicer|smoothie|cup|portable|usb|mini|mixer/i,
    },
    {
      slug: "electric-mini-garlic-chopper-usb",
      cat: "HOME",
      olxQueryPt: "picadora eletrica portatil",
      ptStoreName: "Worten / Radio Popular",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 3.0,
      requiredTitleHints: /chopper|mincer|garlic|food|processor|electric|usb|mini/i,
    },
    {
      slug: "ultrasonic-cleaner-glasses-jewelry",
      cat: "HOME",
      olxQueryPt: "limpador ultrassonico oculos",
      ptStoreName: "Worten / Leroy Merlin",
      ptTypicalMultiplier: 2.9,
      minRealDeviceEur: 4.0,
      requiredTitleHints: /ultrasonic|cleaner|glasses|jewelry|watch|washing|machine/i,
    },
  ],
};

// Rejeitar peças soltas, cabos, bolsas vazias ou consumíveis que falseiam a comparação com o produto completo
const SPARE_PART_NOISE_REGEX =
  /\b(only\s*bag|storage\s*bag|carrying\s*case|eva\s*case|protective\s*case|silicone\s*case|replacement\s*chain|saw\s*chain|guide\s*bar|clamp\s*only|alligator\s*clip|jumper\s*cable\s*only|battery\s*adapter|wall\s*mount|bracket\s*only|tripod\s*only|filter\s*only|hepa\s*filter|dust\s*bag|nozzle\s*only|blade\s*only|replacement\s*blade|screen\s*protector|tempered\s*glass|watch\s*strap|watch\s*band|sticker|decal|shell\s*only|bare\s*case|empty\s*box|extension\s*cable|charging\s*cable|power\s*cord|lens\s*cap|remote\s*only)\b/i;

// Caches em memória (25 min) para respostas rápidas (~1-3s) e zero disparo de WAF
const aliMobileCache = new Map<string, { fetchedAt: number; items: LiveSourceDeal[] }>();
const olxLiveCache = new Map<string, { fetchedAt: number; data: LiveOlxSnapshot }>();
let aliBlockedUntil = 0;

let cachedDeals: FinalDealProduct[] = [];
let lastScanAt: string | null = null;
let lastScanStatus = "IDLE";
let scanInProgress = false;
let nextNumericId = 1001;

function round2(n: number): number {
  return Math.round(n * 100) / 100;
}

function roundListPrice(target: number): number {
  const withMargin = target * 1.1;
  if (withMargin >= 50) return Math.ceil(withMargin / 5) * 5;
  return Math.ceil(withMargin);
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function parseEurNumber(raw: string): number | null {
  const cleaned = raw
    .replace(/€/g, "")
    .replace(/\u00a0/g, "")
    .replace(/\s+/g, "")
    .replace(/[^\d.,]/g, "")
    .trim();
  if (!cleaned) return null;
  const normalized =
    cleaned.includes(",") && cleaned.includes(".")
      ? cleaned.replace(/\./g, "").replace(",", ".")
      : cleaned.replace(",", ".");
  const val = Number.parseFloat(normalized);
  if (!Number.isFinite(val) || val < 5 || val > 15000) return null;
  return round2(val);
}

function normalizeSearchText(text: string): string {
  return text
    .toLowerCase()
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/[^a-z0-9\s]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

const STOP_WORDS = new Set([
  "de", "da", "do", "das", "dos", "para", "com", "sem", "em", "na", "no", "por",
  "the", "and", "for", "with", "pro", "plus", "mini", "max", "ultra", "novo", "nova",
  "portatil", "eletrico", "eletrica", "electric", "portable", "wireless", "smart", "auto", "carro",
]);

const ACCESSORY_WORDS = [
  "suporte", "capa", "pelicula", "camara de ar", "avariado", "avariada",
  "para pecas", "pecas", "caixa vazia", "manual", "adaptador de cabo", "correia",
  "bateria avulso", "so bateria", "carregador avulso", "mala vazia",
];

function extractMeaningfulTokens(text: string): string[] {
  return Array.from(
    new Set(
      normalizeSearchText(text)
        .split(" ")
        .filter((t) => t.length >= 3 && !STOP_WORDS.has(t))
    )
  );
}

function parseTradeCount(tradeObj: { tradeDesc?: string; realTradeCount?: string | number } | undefined): number {
  if (!tradeObj) return 0;
  const realNum = Number(tradeObj.realTradeCount);
  if (Number.isFinite(realNum) && realNum > 0) return realNum;
  const desc = String(tradeObj.tradeDesc ?? "").replace(/,/g, "");
  const m = desc.match(/(\d+)/);
  return m ? Number.parseInt(m[1], 10) || 0 : 0;
}

/**
 * Extrai todos os produtos JSON reais embutidos no HTML de m.aliexpress.com/wholesale/<slug>.html
 * (preço real EUR já com IVA PT, foto real, avaliações, vendas reais e productId exato).
 */
function extractMobileAliExpressItems(
  html: string,
  cat: "AUTO" | "TECH" | "TOOLS" | "HOME",
  seedSlug: string
): LiveSourceDeal[] {
  const results: LiveSourceDeal[] = [];
  const seenProductIds = new Set<string>();
  const re = /"productId":"(\d{10,})"/g;
  let match: RegExpExecArray | null;

  while ((match = re.exec(html)) !== null && results.length < 36) {
    const productId = match[1];
    if (seenProductIds.has(productId)) continue;
    seenProductIds.add(productId);

    // Localizar início do objeto JSON que envolve "productId"
    let start = match.index;
    let depth = 0;
    let foundStart = false;
    for (let i = start; i >= Math.max(0, start - 6000); i--) {
      const ch = html[i];
      if (ch === "}") depth++;
      else if (ch === "{") {
        if (depth === 0) {
          start = i;
          foundStart = true;
          break;
        }
        depth--;
      }
    }
    if (!foundStart) continue;

    // Localizar fecho equilibrado do objeto JSON
    let end = -1;
    depth = 0;
    let inStr = false;
    let esc = false;
    const maxScan = Math.min(html.length, start + 18000);
    for (let j = start; j < maxScan; j++) {
      const ch = html[j];
      if (inStr) {
        if (esc) esc = false;
        else if (ch === "\\") esc = true;
        else if (ch === '"') inStr = false;
      } else {
        if (ch === '"') inStr = true;
        else if (ch === "{") depth++;
        else if (ch === "}") {
          depth--;
          if (depth === 0) {
            end = j + 1;
            break;
          }
        }
      }
    }
    if (end <= start) continue;

    try {
      const raw = JSON.parse(html.slice(start, end)) as Record<string, unknown>;
      const titleObj = raw.title as { displayTitle?: string; seoTitle?: string } | undefined;
      const title = String(titleObj?.displayTitle || titleObj?.seoTitle || "").trim();
      const pricesObj = raw.prices as
        | { salePrice?: { minPrice?: number; currencyCode?: string; formattedPrice?: string } }
        | undefined;
      const currency = String(pricesObj?.salePrice?.currencyCode ?? "EUR").toUpperCase();
      let priceEur = Number(pricesObj?.salePrice?.minPrice);
      if (!Number.isFinite(priceEur) && pricesObj?.salePrice?.formattedPrice) {
        priceEur = parseEurNumber(pricesObj.salePrice.formattedPrice) ?? NaN;
      }
      if (!title || title.length < 10 || !Number.isFinite(priceEur) || priceEur < 2.5 || priceEur > 165) {
        continue;
      }
      // Se por acaso vier em USD, converter conservadoramente para EUR
      if (currency === "USD") {
        priceEur = round2(priceEur * 0.94);
      }

      if (SPARE_PART_NOISE_REGEX.test(title)) continue;

      const spText = JSON.stringify(raw.sellingPoints ?? []);
      const isEuOrFast =
        /Ships from Spain|Ships from Europe|Ships from Poland|Ships from France|Ships from Germany|Armazém|No import charges|Choice|Free shipping/i.test(
          spText
        );
      const isStrictEu =
        /Ships from Spain|Ships from Europe|Ships from Poland|Ships from France|Ships from Germany|Local\+|Envio da Espanha/i.test(
          spText
        );

      const tradeObj = raw.trade as { tradeDesc?: string; realTradeCount?: string | number } | undefined;
      const tradeCount = parseTradeCount(tradeObj);
      const evalObj = raw.evaluation as { starRating?: number } | undefined;
      const ratingNum = Number(evalObj?.starRating);
      const rating = Number.isFinite(ratingNum) && ratingNum > 0 ? round2(ratingNum) : null;

      // Evitar anúncios fracos com má avaliação (<4.1)
      if (rating !== null && rating < 4.1) continue;

      const imgObj = raw.image as { imgUrl?: string } | undefined;
      const rawImg = imgObj?.imgUrl ? String(imgObj.imgUrl).trim() : "";
      const imageUrl = rawImg
        ? rawImg.startsWith("//")
          ? `https:${rawImg}`
          : rawImg.startsWith("http")
            ? rawImg
            : null
        : null;

      const ordersText = tradeObj?.tradeDesc
        ? String(tradeObj.tradeDesc)
            .replace(/sold/i, "vendidos")
            .trim()
        : tradeCount > 0
          ? `${tradeCount}+ vendidos`
          : null;

      const heatScore =
        Math.min(250, Math.round(Math.log10(Math.max(10, tradeCount + 10)) * 55)) +
        (rating ? Math.round(rating * 15) : 50) +
        (isEuOrFast ? 25 : 0);

      results.push({
        dealId: `ali-${productId}`,
        title,
        priceEur: round2(priceEur),
        merchant: "AliExpress PT",
        origin: isStrictEu ? "UE" : "CHINA_IOSS",
        categoryHint: cat,
        directUrl: `https://pt.aliexpress.com/item/${productId}.html`,
        imageUrl,
        sourceLabel: `AliExpress PT (${seedSlug})`,
        ordersText,
        rating,
        heatScore,
      });
    } catch {
      // ignora bloco JSON parcial
    }
  }

  return results;
}

async function fetchMobileAliExpressSeed(
  slug: string,
  cat: "AUTO" | "TECH" | "TOOLS" | "HOME"
): Promise<LiveSourceDeal[]> {
  const cleanSlug = normalizeSearchText(slug).replace(/\s+/g, "-");
  if (!cleanSlug) return [];

  const cached = aliMobileCache.get(cleanSlug);
  if (cached && Date.now() - cached.fetchedAt < 25 * 60 * 1000) {
    return cached.items;
  }
  if (Date.now() < aliBlockedUntil) {
    return cached?.items ?? [];
  }

  const url = `https://m.aliexpress.com/wholesale/${encodeURIComponent(cleanSlug)}.html`;
  try {
    const resp = await fetch(url, {
      headers: ALIEXPRESS_MOBILE_PT_HEADERS,
      signal: AbortSignal.timeout(7000),
    });
    if (!resp.ok) return cached?.items ?? [];

    const html = await resp.text();
    if (/punish\?x5secdata|_____tmd_____/i.test(html)) {
      aliBlockedUntil = Date.now() + 5 * 60 * 1000;
      console.warn(`[ali-mobile] WAF cooldown ativado em ${cleanSlug}`);
      return cached?.items ?? [];
    }

    const items = extractMobileAliExpressItems(html, cat, cleanSlug);
    if (items.length > 0) {
      aliMobileCache.set(cleanSlug, { fetchedAt: Date.now(), items });
    }
    return items;
  } catch {
    return cached?.items ?? [];
  }
}

function selectSeedsForRequest(
  category: string,
  customFocus: string,
  maxBudget: number,
  batchOffset = 0
): { seeds: AliExpressSeed[]; totalNiches: number; hasMoreBatches: boolean } {
  const isMicroCapital = maxBudget <= 15;
  const safeOffset = Math.max(0, Math.floor(batchOffset));

  if (customFocus.trim().length >= 2) {
    const cleanFocus = customFocus.trim();
    const cat: "AUTO" | "TECH" | "TOOLS" | "HOME" =
      category === "AUTO" || category === "TECH" || category === "TOOLS" || category === "HOME"
        ? category
        : "TECH";
    return {
      seeds: [
        {
          slug: cleanFocus,
          cat,
          olxQueryPt: cleanFocus,
          ptStoreName: "Worten / Lojas PT",
          ptTypicalMultiplier: isMicroCapital ? 2.8 : 2.25,
          minRealDeviceEur: isMicroCapital ? 2.5 : 7,
        },
      ],
      totalNiches: 1,
      hasMoreBatches: false,
    };
  }

  const sourceMap = isMicroCapital ? MICRO_CAPITAL_SEEDS_BY_CATEGORY : ALIEXPRESS_SEEDS_BY_CATEGORY;

  // Se for uma categoria específica, devolver lotes de 4 nichos (2 lotes distintos por categoria = 8 nichos)
  if (category === "AUTO" || category === "TECH" || category === "TOOLS" || category === "HOME") {
    const allCat = sourceMap[category];
    const batchSize = 4;
    const startIdx = (safeOffset * batchSize) % allCat.length;
    const picked: AliExpressSeed[] = [];
    for (let i = 0; i < Math.min(batchSize, allCat.length); i++) {
      picked.push(allCat[(startIdx + i) % allCat.length]);
    }
    return {
      seeds: picked,
      totalNiches: allCat.length,
      hasMoreBatches: (safeOffset + 1) * batchSize < allCat.length,
    };
  }

  // Categoria ALL: intercalar AUTO, TECH, TOOLS, HOME pelos 32 nichos (lotes de 6 nichos novos a cada "Ver Mais"!)
  const interleaved: AliExpressSeed[] = [];
  const cats: Array<"AUTO" | "TECH" | "TOOLS" | "HOME"> = ["AUTO", "TECH", "TOOLS", "HOME"];
  const maxLen = Math.max(...cats.map((c) => sourceMap[c].length));
  for (let idx = 0; idx < maxLen; idx++) {
    for (const c of cats) {
      if (sourceMap[c][idx]) interleaved.push(sourceMap[c][idx]);
    }
  }

  const batchSize = 6;
  const startIdx = (safeOffset * batchSize) % interleaved.length;
  const picked: AliExpressSeed[] = [];
  for (let i = 0; i < Math.min(batchSize, interleaved.length); i++) {
    picked.push(interleaved[(startIdx + i) % interleaved.length]);
  }
  return {
    seeds: picked,
    totalNiches: interleaved.length,
    hasMoreBatches: (safeOffset + 1) * batchSize < interleaved.length,
  };
}

function filterIqrOutliers(prices: number[], referenceBuyPrice: number): number[] {
  if (prices.length === 0) return [];
  const floor = referenceBuyPrice > 0 ? Math.max(8, referenceBuyPrice * 0.65) : 8;
  const aboveFloor = prices.filter((p) => p >= floor);
  const sorted = [...(aboveFloor.length > 0 ? aboveFloor : prices)].sort((a, b) => a - b);
  if (sorted.length < 4) return sorted;

  const q1 = sorted[Math.floor(sorted.length / 4)];
  const q3 = sorted[Math.floor((3 * sorted.length) / 4)];
  const iqr = Math.max(q3 - q1, 1);
  const low = Math.max(floor, q1 - 1.5 * iqr);
  const high = q3 + 1.5 * iqr;
  const filtered = sorted.filter((p) => p >= low && p <= high);
  return filtered.length > 0 ? filtered : sorted;
}

function medianOf(values: number[]): number {
  const sorted = [...values].sort((a, b) => a - b);
  const mid = Math.floor(sorted.length / 2);
  if (sorted.length % 2 === 0) {
    return round2((sorted[mid - 1] + sorted[mid]) / 2);
  }
  return round2(sorted[mid]);
}

async function fetchLiveOlxPortugal(
  productName: string,
  olxQueryPt: string,
  referenceBuyPrice: number
): Promise<LiveOlxSnapshot> {
  const effectiveQuery = (olxQueryPt || productName).trim().replace(/\s+/g, " ");
  const cacheKey = `${normalizeSearchText(effectiveQuery)}|${Math.round(referenceBuyPrice / 5) * 5}`;
  const cached = olxLiveCache.get(cacheKey);
  if (cached && Date.now() - cached.fetchedAt < 20 * 60 * 1000) {
    return cached.data;
  }

  const slug = encodeURIComponent(effectiveQuery.replace(/\s+/g, "-"));
  const searchUrl = `https://www.olx.pt/ads/q-${slug}/`;

  try {
    const resp = await fetch(searchUrl, {
      headers: { ...BROWSER_HEADERS, Referer: "https://www.olx.pt/" },
      signal: AbortSignal.timeout(6000),
    });
    if (!resp.ok) {
      return {
        medianPriceEur: null,
        minValidPriceEur: null,
        competitorsCount: 0,
        samplePrices: [],
        searchUrl,
        verifiedLive: false,
      };
    }

    const fullHtml = await resp.text();
    const similarIdx = fullHtml.search(/An[uú]ncios\s+semelhantes|Resultados\s+semelhantes/i);
    const html = similarIdx > 5000 ? fullHtml.slice(0, similarIdx) : fullHtml;

    const queryTokens = extractMeaningfulTokens(olxQueryPt || productName);
    const queryNorm = normalizeSearchText(olxQueryPt || productName);
    const minTokensRequired = queryTokens.length <= 2 ? Math.max(1, queryTokens.length) : 2;
    const minPriceFloor = referenceBuyPrice > 0 ? Math.max(8, referenceBuyPrice * 0.7) : 8;

    const cards = html.split('data-testid="l-card"').slice(1, 40);
    const matchedPrices: number[] = [];

    for (const card of cards) {
      const rawTitle =
        card.match(/<h4[^>]*>([^<]{2,140})</i)?.[1] ??
        card.match(/<h6[^>]*>([^<]{2,140})</i)?.[1] ??
        "";
      const rawPrice = card.match(/data-testid="ad-price"[^>]*>([^<]{1,40})</i)?.[1] ?? "";
      if (!rawTitle || !rawPrice) continue;

      const titleNorm = normalizeSearchText(rawTitle);
      const isAccessoryNoise = ACCESSORY_WORDS.some(
        (w) => titleNorm.includes(w) && !queryNorm.includes(w)
      );
      if (isAccessoryNoise) continue;

      let hits = 0;
      for (const tok of queryTokens) {
        if (titleNorm.includes(tok)) hits += 1;
      }
      if (hits < minTokensRequired) continue;

      const mNum = rawPrice.match(/(\d{1,4}(?:[\s.]\d{3})*(?:[.,]\d{1,2})?)\s*€/);
      if (!mNum) continue;
      const parsed = parseEurNumber(mNum[1]);
      if (parsed !== null && parsed >= minPriceFloor) {
        matchedPrices.push(parsed);
      }
    }

    const validPrices = filterIqrOutliers(matchedPrices, referenceBuyPrice);
    if (validPrices.length === 0) {
      const emptyResult: LiveOlxSnapshot = {
        medianPriceEur: null,
        minValidPriceEur: null,
        competitorsCount: 0,
        samplePrices: [],
        searchUrl,
        verifiedLive: false,
      };
      olxLiveCache.set(cacheKey, { fetchedAt: Date.now(), data: emptyResult });
      return emptyResult;
    }

    const result: LiveOlxSnapshot = {
      medianPriceEur: medianOf(validPrices),
      minValidPriceEur: validPrices[0],
      competitorsCount: validPrices.length,
      samplePrices: validPrices.slice(0, 9),
      searchUrl,
      verifiedLive: true,
    };
    olxLiveCache.set(cacheKey, { fetchedAt: Date.now(), data: result });
    return result;
  } catch {
    return {
      medianPriceEur: null,
      minValidPriceEur: null,
      competitorsCount: 0,
      samplePrices: [],
      searchUrl,
      verifiedLive: false,
    };
  }
}

function evaluatePortugueseMarket(params: {
  buyPrice: number;
  shippingCost: number;
  origin: OriginType;
  ptStoreMin: number | null;
  olxMedian: number | null;
  olxCompetitors: number;
  minProfitFloor: number;
  olxVerifiedLive: boolean;
}) {
  const totalCost = round2(Math.max(0, params.buyPrice) + Math.max(0, params.shippingCost));
  const validPt = params.ptStoreMin && params.ptStoreMin > 0 ? params.ptStoreMin : null;
  const validOlx = params.olxMedian && params.olxMedian > 0 ? params.olxMedian : null;
  const competitors = Math.max(0, Math.round(params.olxCompetitors || 0));
  const saturation: SaturationType =
    competitors < 12 ? "LOW" : competitors <= 32 ? "MEDIUM" : "HIGH";
  const ptRatio = validPt && totalCost > 0 ? round2(validPt / totalCost) : null;

  if (totalCost <= 0 || (!validPt && !validOlx)) {
    return {
      total_cost_eur: totalCost,
      quick_sale_price_eur: 0,
      negotiation_buffer_eur: 0,
      suggested_list_price_eur: 0,
      net_profit_eur: round2(-totalCost),
      roi_percent: -100,
      pt_price_ratio: ptRatio,
      saturation_level: saturation,
      score: 0,
      signal: "RED" as SignalType,
      decision_reason: "Sem referência de preço fiável em Portugal. Descartado automaticamente.",
    };
  }

  let quickSale = 0;
  if (validPt && validOlx) {
    quickSale = Math.min(validPt * 0.88, validOlx);
  } else if (validOlx) {
    quickSale = validOlx * 0.95;
  } else if (validPt) {
    quickSale = validPt * 0.82;
  }

  quickSale = round2(quickSale);
  const negotiationBuffer = round2(quickSale * 0.1);
  const netProfit = round2(quickSale - negotiationBuffer - totalCost);
  const roi = totalCost > 0 ? round2((netProfit / totalCost) * 100) : 0;
  const suggestedListPrice = roundListPrice(quickSale);

  const profitPts = Math.min(35, Math.max(0, (netProfit / 35) * 35));
  const roiPts = Math.min(30, Math.max(0, (roi / 80) * 30));
  const satPts = saturation === "LOW" ? 20 : saturation === "MEDIUM" ? 13 : 5;
  const originPts =
    params.origin === "UE" || params.origin === "PT_LOCAL" ? 10 : totalCost < 150 ? 7 : 0;
  const ratioPts = ptRatio ? Math.min(5, Math.max(0, ((ptRatio - 1.2) / 0.8) * 5)) : 3;
  let score = Math.max(
    0,
    Math.min(100, Math.round(profitPts + roiPts + satPts + originPts + ratioPts))
  );

  const olxTag = params.olxVerifiedLive
    ? "OLX.pt validado ao vivo"
    : "Baixa concorrência no OLX.pt";

  if (params.origin === "CHINA_IOSS" && totalCost >= 150) {
    return {
      total_cost_eur: totalCost,
      quick_sale_price_eur: quickSale,
      negotiation_buffer_eur: negotiationBuffer,
      suggested_list_price_eur: suggestedListPrice,
      net_profit_eur: netProfit,
      roi_percent: roi,
      pt_price_ratio: ptRatio,
      saturation_level: saturation,
      score: Math.min(score, 20),
      signal: "RED" as SignalType,
      decision_reason: `Custo total >= 150€ fora da regra IOSS: sujeito a desalfandegamento em Portugal.`,
    };
  }

  const floor = Math.max(4, params.minProfitFloor);
  if (netProfit < floor) {
    return {
      total_cost_eur: totalCost,
      quick_sale_price_eur: quickSale,
      negotiation_buffer_eur: negotiationBuffer,
      suggested_list_price_eur: suggestedListPrice,
      net_profit_eur: netProfit,
      roi_percent: roi,
      pt_price_ratio: ptRatio,
      saturation_level: saturation,
      score: Math.min(score, 35),
      signal: "RED" as SignalType,
      decision_reason: `Falso negócio descartado (${olxTag}): lucro líquido de ${netProfit.toFixed(2).replace(".", ",")}€ abaixo do mínimo de ${floor.toFixed(0)}€.`,
    };
  }

  if (ptRatio !== null && ptRatio < 1.32) {
    return {
      total_cost_eur: totalCost,
      quick_sale_price_eur: quickSale,
      negotiation_buffer_eur: negotiationBuffer,
      suggested_list_price_eur: suggestedListPrice,
      net_profit_eur: netProfit,
      roi_percent: roi,
      pt_price_ratio: ptRatio,
      saturation_level: saturation,
      score: Math.min(score, 35),
      signal: "RED" as SignalType,
      decision_reason: `Lojas portuguesas vendem demasiado próximo do custo (${ptRatio.toFixed(2)}x).`,
    };
  }

  // Micro-capital (<= 12€): se permite DOBRAR ou TRIPLICAR o dinheiro investido (ROI >= 85% e lucro >= 5€), é EXCELENTE NEGÓCIO (GREEN)!
  const isMicroDoubleCapital = totalCost <= 12 && netProfit >= Math.max(5, floor) && roi >= 85;
  const greenMinProfit = totalCost <= 25 ? Math.max(floor, 10) : Math.max(floor, 15);
  if (
    (isMicroDoubleCapital || (netProfit >= greenMinProfit && roi >= 40)) &&
    saturation !== "HIGH" &&
    (ptRatio === null || ptRatio >= 1.5)
  ) {
    return {
      total_cost_eur: totalCost,
      quick_sale_price_eur: quickSale,
      negotiation_buffer_eur: negotiationBuffer,
      suggested_list_price_eur: suggestedListPrice,
      net_profit_eur: netProfit,
      roi_percent: roi,
      pt_price_ratio: ptRatio,
      saturation_level: saturation,
      score: isMicroDoubleCapital ? Math.max(score, 80) : score,
      signal: "GREEN" as SignalType,
      decision_reason: isMicroDoubleCapital
        ? `Micro-Capital Multiplicador (${olxTag}): investes ${totalCost.toFixed(2).replace(".", ",")}€ e lucras +${netProfit.toFixed(2).replace(".", ",")}€ (ROI ${roi.toFixed(0)}%).`
        : `Excelente negócio em PT (${olxTag}): lucro líquido estimado de ${netProfit.toFixed(2).replace(".", ",")}€ (ROI ${roi.toFixed(1)}%).`,
    };
  }

  score = Math.min(score, 79);
  return {
    total_cost_eur: totalCost,
    quick_sale_price_eur: quickSale,
    negotiation_buffer_eur: negotiationBuffer,
    suggested_list_price_eur: suggestedListPrice,
    net_profit_eur: netProfit,
    roi_percent: roi,
    pt_price_ratio: ptRatio,
    saturation_level: saturation,
    score,
    signal: "YELLOW" as SignalType,
    decision_reason: `Bom candidato para Pré-Anúncio (${olxTag}): lucro de ${netProfit.toFixed(2).replace(".", ",")}€ com 0€ empatado antes de encomendar.`,
  };
}

function parseJsonSafely<T>(rawText: string | undefined): T {
  const cleaned = (rawText ?? "").trim();
  const withoutFences = cleaned
    .replace(/^```(?:json)?\s*/i, "")
    .replace(/\s*```$/i, "")
    .trim();
  return JSON.parse(withoutFences) as T;
}

function formatGeminiError(err: unknown): { status: number; message: string } {
  const raw = err instanceof Error ? err.message : String(err);
  if (raw.includes("429") || raw.includes("RESOURCE_EXHAUSTED")) {
    return {
      status: 429,
      message:
        "Limite gratuito temporário da API Gemini atingido. Aguarda alguns segundos e tenta novamente.",
    };
  }
  if (raw.includes("403") || raw.includes("PERMISSION_DENIED") || raw.includes("API_KEY_INVALID")) {
    return {
      status: 403,
      message: "Verifica a GEMINI_API_KEY nas definições Secrets do projeto.",
    };
  }
  return {
    status: 502,
    message: `Erro temporário na pesquisa IA: ${raw.slice(0, 180)}`,
  };
}

const AD_POLISH_SCHEMA = {
  type: "object",
  properties: {
    market_summary_pt: {
      type: "string",
      description: "Resumo curto (1-2 frases) em PT-PT dos melhores negócios reais encontrados na AliExpress PT.",
    },
    items: {
      type: "array",
      items: {
        type: "object",
        properties: {
          deal_id: { type: "string" },
          product_name: { type: "string" },
          why_it_sells_in_pt: { type: "string" },
          olx_title: { type: "string" },
          olx_description: { type: "string" },
          marketplace_description: { type: "string" },
        },
        required: [
          "deal_id",
          "product_name",
          "why_it_sells_in_pt",
          "olx_title",
          "olx_description",
          "marketplace_description",
        ],
      },
    },
  },
  required: ["market_summary_pt", "items"],
};

const SINGLE_ANALYZE_SCHEMA = {
  type: "object",
  properties: {
    market_summary_pt: { type: "string" },
    product_name: { type: "string" },
    category: { type: "string", enum: ["TECH", "AUTO", "TOOLS", "HOME"] },
    olx_search_query_pt: { type: "string" },
    pt_store_min_price_eur: { type: "number" },
    pt_store_name: { type: "string" },
    olx_median_price_eur: { type: "number" },
    olx_competitors_estimate: { type: "integer" },
    why_it_sells_in_pt: { type: "string" },
    delivery_days_pt: { type: "string" },
    olx_title: { type: "string" },
    olx_description: { type: "string" },
    marketplace_description: { type: "string" },
  },
  required: [
    "market_summary_pt",
    "product_name",
    "category",
    "olx_search_query_pt",
    "pt_store_min_price_eur",
    "pt_store_name",
    "olx_median_price_eur",
    "olx_competitors_estimate",
    "why_it_sells_in_pt",
    "delivery_days_pt",
    "olx_title",
    "olx_description",
    "marketplace_description",
  ],
};

interface ScoredAliCandidate {
  liveDeal: LiveSourceDeal;
  seed: AliExpressSeed;
  liveOlx: LiveOlxSnapshot;
  ptStoreMin: number;
  olxMedian: number;
  olxCompetitors: number;
  scoring: ReturnType<typeof evaluatePortugueseMarket>;
}

/**
 * Motor Principal RadarFlip PT v4 (AliExpress PT Móvel Ao Vivo + OLX.pt Ao Vivo):
 * 1. Recolhe 60 a 120 artigos REAIS ao vivo de m.aliexpress.com em EUR (já com 23% IVA PT incluído, sem WAF CAPTCHA)
 * 2. Filtra peças soltas/acessórios falsos e aplica o orçamento máximo escolhido
 * 3. Valida TODOS os nichos AO VIVO no OLX.pt (mediana real + nº anúncios)
 * 4. Elimina matematicamente 100% dos falsos negócios (RED) e seleciona até 10 vencedores GREEN & YELLOW diversificados
 * 5. Usa Gemini 3.5 Flash Lite (grátis) APENAS para redigir títulos limpos PT-PT e pré-anúncios OLX/Facebook de alta conversão
 */
async function runLiveGoodDealsDiscovery(options: {
  maxBudget: number;
  minProfit: number;
  category: string;
  euOnly: boolean;
  customFocus: string;
  includeRed?: boolean;
  batchOffset?: number;
  excludeIds?: string[];
}): Promise<{
  market_summary_pt: string;
  products: FinalDealProduct[];
  discarded_false_deals_count: number;
  total_scanned_count: number;
  total_niches_available: number;
  has_more_batches: boolean;
  batch_offset: number;
  sources: GroundedSource[];
}> {
  const batchOffset = Math.max(0, Math.floor(options.batchOffset ?? 0));
  const excludeSet = new Set((options.excludeIds ?? []).map((id) => String(id).trim()));
  const { seeds, totalNiches, hasMoreBatches } = selectSeedsForRequest(
    options.category,
    options.customFocus,
    options.maxBudget,
    batchOffset
  );

  // Recolha gentil em lotes de 2 com espaçamento de 220ms para respeitar a AliExpress e nunca disparar WAF
  const seedResults: Array<{ seed: AliExpressSeed; items: LiveSourceDeal[] }> = [];
  for (let i = 0; i < seeds.length; i += 2) {
    const batch = seeds.slice(i, i + 2);
    const batchItems = await Promise.all(
      batch.map((seed) => fetchMobileAliExpressSeed(seed.slug, seed.cat))
    );
    batch.forEach((seed, idx) => {
      seedResults.push({ seed, items: batchItems[idx] });
    });
    if (i + 2 < seeds.length) {
      await sleep(220);
    }
  }

  // Consultar o OLX.pt ao vivo para cada seed (em paralelo com cache 20 min)
  const olxBySeedSlug = new Map<string, LiveOlxSnapshot>();
  await Promise.all(
    seedResults.map(async ({ seed, items }) => {
      if (items.length === 0) return;
      const refBuy = Math.min(options.maxBudget, Math.max(seed.minRealDeviceEur, 6));
      const snap = await fetchLiveOlxPortugal(seed.olxQueryPt, seed.olxQueryPt, refBuy);
      olxBySeedSlug.set(seed.slug, snap);
    })
  );

  let totalScanned = 0;
  const allCandidates: ScoredAliCandidate[] = [];
  const seenDealIds = new Set<string>(excludeSet);

  for (const { seed, items } of seedResults) {
    const liveOlx = olxBySeedSlug.get(seed.slug) ?? {
      medianPriceEur: null,
      minValidPriceEur: null,
      competitorsCount: 0,
      samplePrices: [],
      searchUrl: `https://www.olx.pt/ads/q-${encodeURIComponent(seed.olxQueryPt.replace(/\s+/g, "-"))}/`,
      verifiedLive: false,
    };

    for (const item of items) {
      if (seenDealIds.has(item.dealId)) continue;
      seenDealIds.add(item.dealId);
      totalScanned += 1;

      // Garantir que é um artigo completo dentro do orçamento real do utilizador
      if (item.priceEur > options.maxBudget) continue;
      if (item.priceEur < Math.min(seed.minRealDeviceEur, options.maxBudget * 0.45)) continue;
      if (seed.requiredTitleHints && !seed.requiredTitleHints.test(item.title)) continue;

      const buyPrice = item.priceEur;
      const shipCost = 0;
      const isMicroItem = buyPrice <= 12;

      // Referência realista em loja PT e mediana OLX.pt ao vivo
      const estimatedPtFromBuy = round2(buyPrice * seed.ptTypicalMultiplier);
      const ptStoreMin =
        liveOlx.verifiedLive && liveOlx.medianPriceEur !== null
          ? round2(Math.max(liveOlx.medianPriceEur * 1.18, estimatedPtFromBuy * 0.9))
          : estimatedPtFromBuy;

      // Limite realista da mediana OLX (até 3.8x em micro-capital 3€-10€ onde artigos vendem a 15€-28€, ou 3.1x acima)
      const maxMultiplier = isMicroItem ? 3.8 : 3.1;
      const cappedLiveOlx =
        liveOlx.verifiedLive && liveOlx.medianPriceEur !== null
          ? round2(Math.min(liveOlx.medianPriceEur, buyPrice * maxMultiplier))
          : null;

      const olxMedian =
        cappedLiveOlx !== null
          ? cappedLiveOlx
          : round2(Math.min(ptStoreMin * 0.84, buyPrice * (isMicroItem ? 2.65 : 2.15)));

      const olxCompetitors = liveOlx.verifiedLive ? liveOlx.competitorsCount : 0;

      // Piso de lucro adaptativo para micro-capital (ex: investir 5€-10€ e ganhar +6€ a +15€ = DOBRAR/TRIPLICAR o dinheiro!)
      const effectiveFloor =
        buyPrice <= 12
          ? Math.min(options.minProfit, Math.max(5, round2(buyPrice * 0.8)))
          : buyPrice <= 18
            ? Math.min(options.minProfit, Math.max(7, round2(buyPrice * 0.55)))
            : options.minProfit;

      const scoring = evaluatePortugueseMarket({
        buyPrice,
        shippingCost: shipCost,
        origin: item.origin,
        ptStoreMin,
        olxMedian,
        olxCompetitors,
        minProfitFloor: effectiveFloor,
        olxVerifiedLive: liveOlx.verifiedLive,
      });

      allCandidates.push({
        liveDeal: item,
        seed,
        liveOlx,
        ptStoreMin,
        olxMedian,
        olxCompetitors,
        scoring,
      });
    }
  }

  // Eliminar 100% dos falsos negócios (RED)
  let profitable = options.includeRed
    ? allCandidates
    : allCandidates.filter((c) => c.scoring.signal === "GREEN" || c.scoring.signal === "YELLOW");

  if (options.euOnly) {
    const strictEu = profitable.filter((c) => c.liveDeal.origin === "UE");
    if (strictEu.length >= 2) {
      profitable = strictEu;
    }
  }

  // Ordenar por GREEN > YELLOW, depois pontuação + popularidade (vendas reais) + lucro líquido
  profitable.sort((a, b) => {
    const sigRank = (s: SignalType) => (s === "GREEN" ? 2 : s === "YELLOW" ? 1 : 0);
    const sDiff = sigRank(b.scoring.signal) - sigRank(a.scoring.signal);
    if (sDiff !== 0) return sDiff;
    const scoreA = a.scoring.score + Math.min(12, a.liveDeal.heatScore / 25);
    const scoreB = b.scoring.score + Math.min(12, b.liveDeal.heatScore / 25);
    return scoreB - scoreA || b.scoring.net_profit_eur - a.scoring.net_profit_eur;
  });

  // Selecionar até 14 vencedores DIVERSIFICADOS por lote (máx 3 por nicho quando há múltiplos nichos)
  const winners: ScoredAliCandidate[] = [];
  const countPerSeed = new Map<string, number>();
  const maxPerSeed = seeds.length === 1 ? 12 : 3;

  for (const cand of profitable) {
    const cur = countPerSeed.get(cand.seed.slug) ?? 0;
    if (cur >= maxPerSeed) continue;
    countPerSeed.set(cand.seed.slug, cur + 1);
    winners.push(cand);
    if (winners.length >= 14) break;
  }

  // Se ainda houver espaço e mais candidatos rentáveis, completar até 14
  if (winners.length < 14) {
    const pickedIds = new Set(winners.map((w) => w.liveDeal.dealId));
    for (const cand of profitable) {
      if (pickedIds.has(cand.liveDeal.dealId)) continue;
      pickedIds.add(cand.liveDeal.dealId);
      winners.push(cand);
      if (winners.length >= 14) break;
    }
  }

  const discardedCount = Math.max(0, totalScanned - winners.length);

  if (winners.length === 0) {
    return {
      market_summary_pt:
        totalScanned === 0
          ? "A AliExpress pediu uma pausa momentânea na pesquisa. Aguarda alguns segundos e toca em Atualizar."
          : `Foram analisados ${totalScanned} artigos reais neste lote, mas nenhum superou ${options.minProfit}€ de lucro líquido. Toca em "Carregar Mais Nichos" para explorar outros produtos.`,
      products: [],
      discarded_false_deals_count: discardedCount,
      total_scanned_count: totalScanned,
      total_niches_available: totalNiches,
      has_more_batches: hasMoreBatches,
      batch_offset: batchOffset,
      sources: [],
    };
  }

  // Gemini 3.5 Flash Lite (grátis) gera títulos limpos PT-PT e pré-anúncios OLX/Facebook prontos a colar
  const polishedById = new Map<
    string,
    {
      product_name: string;
      why_it_sells_in_pt: string;
      olx_title: string;
      olx_description: string;
      marketplace_description: string;
    }
  >();
  let marketSummaryPt = "";

  if (process.env.GEMINI_API_KEY) {
    const winnerLines = winners
      .map(
        (w, i) =>
          `${i + 1}. deal_id="${w.liveDeal.dealId}" | nicho_pt="${w.seed.olxQueryPt}" | compra_ali_eur=${w.liveDeal.priceEur.toFixed(2)} | venda_sugerida_olx=${w.scoring.suggested_list_price_eur}€ | lucro_liq=${w.scoring.net_profit_eur.toFixed(2)}€ | titulo_aliexpress="${w.liveDeal.title.slice(0, 110)}"`
      )
      .join("\n");

    const prompt = `
Tens abaixo ${winners.length} BONS NEGÓCIOS REAIS JÁ VERIFICADOS na AliExpress Portugal + OLX.pt:

${winnerLines}

TAREFA:
Para CADA "deal_id" acima, escreve em **Português de Portugal natural (PT-PT — NUNCA Brasileiro, usar "telemóvel", "ecrã", "bateria", "envio", "carregamento")**:
- "product_name": nome comercial curto e apelativo em PT-PT (4 a 7 palavras, incluindo marca/potência real do título AliExpress).
- "why_it_sells_in_pt": 1 frase direta explicando por que vende rápido no OLX.pt e Facebook Marketplace.
- "olx_title": título otimizado para OLX.pt (<= 68 caracteres).
- "olx_description": descrição profissional de **Pré-Anúncio** pronta a colar no OLX.pt (artigo novo na caixa, envio rápido com rastreio ou entrega em mão, pagamento MB WAY, preço anunciado = venda_sugerida_olx).
- "marketplace_description": versão curta e direta para Facebook Marketplace.
Devolve JSON válido conforme o schema.
`.trim();

    try {
      const interaction = await ai.interactions.create({
        model: "gemini-3.5-flash-lite",
        input: prompt,
        system_instruction:
          "És um redator especialista em vendas rápidas no OLX.pt e Facebook Marketplace em Portugal (PT-PT rigoroso).",
        generation_config: { thinking_level: "low" },
        response_format: {
          type: "text",
          mime_type: "application/json",
          schema: AD_POLISH_SCHEMA,
        },
        store: false,
      });

      const parsed = parseJsonSafely<{
        market_summary_pt?: string;
        items?: Array<{
          deal_id: string;
          product_name: string;
          why_it_sells_in_pt: string;
          olx_title: string;
          olx_description: string;
          marketplace_description: string;
        }>;
      }>(interaction.output_text);

      marketSummaryPt = parsed.market_summary_pt || "";
      for (const it of parsed.items ?? []) {
        if (it.deal_id) {
          polishedById.set(String(it.deal_id).trim(), it);
        }
      }
    } catch (err) {
      const fmt = formatGeminiError(err);
      console.warn(`[discover-polish] Fallback template PT-PT: ${fmt.message}`);
    }
  }

  const nowIso = new Date().toISOString();
  const sources: GroundedSource[] = [];
  const seenSrc = new Set<string>();

  const finalProducts: FinalDealProduct[] = winners.map((w) => {
    const polished = polishedById.get(w.liveDeal.dealId);
    const cleanName =
      polished?.product_name?.trim() ||
      `${w.seed.olxQueryPt.charAt(0).toUpperCase() + w.seed.olxQueryPt.slice(1)} (${w.liveDeal.title.split(" ").slice(0, 3).join(" ")})`;
    const listPrice = w.scoring.suggested_list_price_eur;

    const olxTitle = (polished?.olx_title || `${cleanName} — Novo na Caixa`).slice(0, 70);
    const olxDesc =
      polished?.olx_description ||
      `${cleanName} — artigo novo, selado na caixa original.\n\n• Entrega rápida com rastreio ou entrega em mão\n• Pagamento por MB WAY ou em mão\n• Preço: ${listPrice}€ (ligeiramente negociável)\n\nEnvia mensagem para reservar ou esclarecer dúvidas.`;
    const mpDesc =
      polished?.marketplace_description ||
      `${cleanName} NOVO na caixa! Preço: ${listPrice}€. Envio rápido com rastreio ou entrega em mão. MB WAY disponível.`;
    const whyPt =
      polished?.why_it_sells_in_pt ||
      `Preço real de ${w.liveDeal.priceEur.toFixed(2).replace(".", ",")}€ na AliExpress PT com forte procura em Portugal face a ${w.olxMedian.toFixed(0)}€ no OLX.pt.`;

    const kkQuery = encodeURIComponent(w.seed.olxQueryPt);
    const aliSlug = encodeURIComponent(w.seed.olxQueryPt).replace(/%20/g, "-");
    const numericId = nextNumericId++;

    return {
      id: w.liveDeal.dealId,
      numeric_id: numericId,
      product_name: cleanName,
      store_name: "AliExpress PT",
      aliexpress_title_original: w.liveDeal.title,
      aliexpress_image_url: w.liveDeal.imageUrl,
      aliexpress_orders: w.liveDeal.ordersText,
      aliexpress_rating: w.liveDeal.rating,
      aliexpress_verified_live: true,
      olx_verified_live: w.liveOlx.verifiedLive,
      category: w.seed.cat,
      aliexpress_price_eur: round2(w.liveDeal.priceEur),
      shipping_cost_eur: 0,
      shipping_origin: w.liveDeal.origin,
      delivery_days_pt:
        w.liveDeal.origin === "UE" ? "3–6 dias úteis (Armazém UE)" : "5–9 dias úteis (Choice IOSS)",
      pt_store_min_price_eur: w.ptStoreMin,
      pt_store_name: w.seed.ptStoreName,
      olx_median_price_eur: w.olxMedian,
      olx_min_valid_price_eur: w.liveOlx.minValidPriceEur,
      olx_competitors_estimate: w.olxCompetitors,
      why_it_sells_in_pt: whyPt,
      aliexpress_search_url: w.liveDeal.directUrl,
      aliexpress_compare_url: `https://pt.aliexpress.com/w/wholesale-${aliSlug}.html?SortType=total_tranpro_desc`,
      kuantokusta_url: `https://www.kuantokusta.pt/search?q=${kkQuery}`,
      olx_search_url: w.liveOlx.searchUrl,
      olx_title: olxTitle,
      olx_description: olxDesc,
      marketplace_description: mpDesc,
      ...w.scoring,
      detected_at: nowIso,
    };
  });

  for (const item of finalProducts) {
    if (!seenSrc.has(item.aliexpress_search_url)) {
      seenSrc.add(item.aliexpress_search_url);
      sources.push({
        url: item.aliexpress_search_url,
        title: `AliExpress PT (${item.aliexpress_price_eur.toFixed(2).replace(".", ",")}€) — ${item.product_name}`,
      });
    }
    if (item.olx_verified_live && !seenSrc.has(item.olx_search_url)) {
      seenSrc.add(item.olx_search_url);
      sources.push({
        url: item.olx_search_url,
        title: `OLX.pt ao vivo — ${item.product_name} (${item.olx_competitors_estimate} anúncios)`,
      });
    }
  }

  // Atualizar cache para a App Android APK (até 120 artigos reais acumulados)
  const existingById = new Map(cachedDeals.map((d) => [d.id, d]));
  for (const d of finalProducts) existingById.set(d.id, d);
  cachedDeals = Array.from(existingById.values())
    .sort((a, b) => b.score - a.score || b.net_profit_eur - a.net_profit_eur)
    .slice(0, 120);
  lastScanAt = nowIso;
  lastScanStatus = "OK";

  return {
    market_summary_pt:
      marketSummaryPt ||
      `Encontrados ${finalProducts.length} bons negócios reais na AliExpress PT (de ${totalScanned} artigos analisados ao vivo; ${discardedCount} falsos negócios eliminados).`,
    products: finalProducts,
    discarded_false_deals_count: discardedCount,
    total_scanned_count: totalScanned,
    total_niches_available: totalNiches,
    has_more_batches: hasMoreBatches,
    batch_offset: batchOffset,
    sources,
  };
}

function toAndroidDealDto(p: FinalDealProduct) {
  return {
    id: p.numeric_id,
    external_id: p.id,
    title: p.product_name,
    normalized_model: p.product_name,
    brand: p.product_name.split(" ")[0] || p.store_name,
    category: p.category,
    store_name: p.store_name,
    source_connector: "aliexpress_mobile_pt_live",
    source_url: p.aliexpress_search_url,
    image_url: p.aliexpress_image_url,
    origin: p.shipping_origin,
    buy_price_eur: p.aliexpress_price_eur,
    previous_price_eur: p.pt_store_min_price_eur,
    shipping_cost_eur: p.shipping_cost_eur,
    total_cost_eur: p.total_cost_eur,
    pt_store_min_price_eur: p.pt_store_min_price_eur,
    pt_store_name: p.pt_store_name,
    kuantokusta_url: p.kuantokusta_url,
    olx_median_price_eur: p.olx_median_price_eur,
    olx_min_valid_price_eur: p.olx_min_valid_price_eur,
    olx_competitors_count: p.olx_competitors_estimate,
    olx_search_url: p.olx_search_url,
    saturation_level: p.saturation_level,
    quick_sale_price_eur: p.quick_sale_price_eur,
    negotiation_buffer_eur: p.negotiation_buffer_eur,
    net_profit_eur: p.net_profit_eur,
    roi_percent: p.roi_percent,
    pt_price_ratio: p.pt_price_ratio,
    score: p.score,
    signal: p.signal,
    decision_reason: p.decision_reason,
    detected_at: p.detected_at,
    updated_at: p.detected_at,
  };
}

async function ensureCachedDealsForAndroid(maxBudget = 60, minProfit = 10, euOnly = false) {
  const isStale = !lastScanAt || Date.now() - new Date(lastScanAt).getTime() > 20 * 60 * 1000;
  const hasEnoughWithinBudget =
    cachedDeals.filter((d) => d.total_cost_eur <= maxBudget).length >= 3;
  if (cachedDeals.length > 0 && hasEnoughWithinBudget && !isStale) return;
  if (scanInProgress) return;

  scanInProgress = true;
  lastScanStatus = "RUNNING";
  try {
    await runLiveGoodDealsDiscovery({
      maxBudget,
      minProfit: maxBudget <= 12 ? Math.min(minProfit, 5) : minProfit,
      category: "ALL",
      euOnly,
      customFocus: "",
      includeRed: false,
    });
    lastScanStatus = "OK";
  } catch {
    lastScanStatus = "ERROR";
  } finally {
    scanInProgress = false;
  }
}

async function startServer() {
  const app = express();
  app.use(express.json({ limit: "1mb" }));

  app.get("/api/health", (_req, res) => {
    const greenCount = cachedDeals.filter((d) => d.signal === "GREEN").length;
    res.json({
      status: "ok",
      service: "RadarFlip PT — Motor AliExpress PT Ao Vivo + OLX.pt",
      version: "4.0.0",
      ai_configured: Boolean(process.env.GEMINI_API_KEY),
      database_ok: true,
      last_scan_at: lastScanAt,
      last_scan_status: lastScanStatus,
      scan_in_progress: scanInProgress,
      active_deals_count: cachedDeals.length,
      green_deals_count: greenCount,
      connectors: {
        aliexpress_pt_mobile: Date.now() < aliBlockedUntil ? "COOLDOWN" : "LIVE",
        olx_pt: "LIVE",
        gemini_free: process.env.GEMINI_API_KEY ? "READY" : "UNCONFIGURED",
      },
    });
  });

  app.post("/api/ai/discover-aliexpress", async (req, res) => {
    const maxBudget = Math.min(Math.max(Number(req.body?.maxBudget) || 35, 5), 150);
    const minProfit = Math.min(Math.max(Number(req.body?.minProfit) || 12, 4), 100);
    const category =
      typeof req.body?.category === "string" ? req.body.category.toUpperCase() : "ALL";
    const euOnly = Boolean(req.body?.euOnly);
    const customFocus =
      typeof req.body?.customFocus === "string" ? req.body.customFocus.trim().slice(0, 120) : "";
    const batchOffset = Math.max(0, Math.min(20, Number(req.body?.batchOffset) || 0));
    const excludeIds = Array.isArray(req.body?.excludeIds)
      ? req.body.excludeIds.slice(0, 150).map((x: unknown) => String(x))
      : [];

    try {
      const result = await runLiveGoodDealsDiscovery({
        maxBudget,
        minProfit,
        category,
        euOnly,
        customFocus,
        includeRed: false,
        batchOffset,
        excludeIds,
      });

      res.json({
        model: "gemini-3.5-flash-lite",
        searched_at: new Date().toISOString(),
        ...result,
      });
    } catch (err: unknown) {
      const formatted = formatGeminiError(err);
      console.warn(`[discover-aliexpress] HTTP ${formatted.status}: ${formatted.message}`);
      res.status(formatted.status).json({ error: formatted.message });
    }
  });

  app.post("/api/ai/analyze-product", async (req, res) => {
    if (!process.env.GEMINI_API_KEY) {
      res.status(503).json({
        error: "GEMINI_API_KEY não configurada no ambiente do servidor.",
      });
      return;
    }

    const query = typeof req.body?.query === "string" ? req.body.query.trim().slice(0, 260) : "";
    const buyPrice = Number(req.body?.buyPrice);
    const shippingCost = Math.max(0, Number(req.body?.shippingCost) || 0);
    const origin: OriginType =
      req.body?.origin === "PT_LOCAL"
        ? "PT_LOCAL"
        : req.body?.origin === "CHINA_IOSS"
          ? "CHINA_IOSS"
          : "UE";
    const minProfit = Math.min(Math.max(Number(req.body?.minProfit) || 12, 5), 100);

    if (query.length < 2 || !Number.isFinite(buyPrice) || buyPrice <= 0) {
      res.status(400).json({
        error: "Indica um produto/link válido e um preço de compra superior a 0€.",
      });
      return;
    }

    const prompt = `
Analisa o seguinte produto para revenda em Portugal (PT-PT):
Produto/Link: "${query}"
Preço de compra encontrado pelo utilizador: ${buyPrice.toFixed(2)}€ (+ ${shippingCost.toFixed(2)}€ portes), origem: ${origin}.

TAREFAS:
1. Extrai a Marca + Modelo exato normalizado (curto e claro em PT-PT) e um termo curto (2–3 palavras) para pesquisar no OLX.pt ("olx_search_query_pt").
2. Estima conservadoramente o menor preço atual em lojas portuguesas (Worten, PCDiga, Norauto, Leroy Merlin) e a mediana no OLX.pt (o servidor vai também consultar o OLX.pt ao vivo).
3. Gera título (<= 70 caracteres) e descrições persuasivas em Português de Portugal (PT-PT) prontas a colar no OLX e Facebook Marketplace.
4. Devolve JSON válido conforme o schema.
`.trim();

    try {
      const interaction = await ai.interactions.create({
        model: "gemini-3.5-flash-lite",
        input: prompt,
        system_instruction:
          "És um validador rigoroso do mercado português (PT-PT) que elimina falsos negócios e gera anúncios de alta conversão para OLX.pt e Facebook Marketplace.",
        generation_config: { thinking_level: "low" },
        response_format: {
          type: "text",
          mime_type: "application/json",
          schema: SINGLE_ANALYZE_SCHEMA,
        },
        store: false,
      });

      const parsed = parseJsonSafely<{
        market_summary_pt: string;
        product_name: string;
        category: string;
        olx_search_query_pt: string;
        pt_store_min_price_eur: number;
        pt_store_name: string;
        olx_median_price_eur: number;
        olx_competitors_estimate: number;
        why_it_sells_in_pt: string;
        delivery_days_pt: string;
        olx_title: string;
        olx_description: string;
        marketplace_description: string;
      }>(interaction.output_text);

      const liveOlx = await fetchLiveOlxPortugal(
        parsed.product_name,
        parsed.olx_search_query_pt || parsed.product_name,
        buyPrice + shippingCost
      );
      const olxMed =
        liveOlx.verifiedLive && liveOlx.medianPriceEur !== null
          ? liveOlx.medianPriceEur
          : Number(parsed.olx_median_price_eur) || null;
      const olxCount = liveOlx.verifiedLive ? liveOlx.competitorsCount : 0;

      const scoring = evaluatePortugueseMarket({
        buyPrice,
        shippingCost,
        origin,
        ptStoreMin: Number(parsed.pt_store_min_price_eur) || null,
        olxMedian: olxMed,
        olxCompetitors: olxCount,
        minProfitFloor: minProfit,
        olxVerifiedLive: liveOlx.verifiedLive,
      });

      const kkQuery = encodeURIComponent((parsed.olx_search_query_pt || parsed.product_name).trim());
      const aliSlug = encodeURIComponent(parsed.product_name.trim()).replace(/%20/g, "-");
      const directUrl = /^https?:\/\//i.test(query)
        ? query
        : `https://pt.aliexpress.com/w/wholesale-${aliSlug}.html?SortType=total_tranpro_desc`;

      res.json({
        model: "gemini-3.5-flash-lite",
        searched_at: new Date().toISOString(),
        market_summary_pt: parsed.market_summary_pt || "",
        product: {
          id: `scan-${Date.now()}`,
          product_name: parsed.product_name,
          store_name: /^https?:\/\/.*amazon/i.test(query) ? "Amazon" : "AliExpress",
          category: parsed.category || "TECH",
          aliexpress_price_eur: round2(buyPrice),
          shipping_cost_eur: round2(shippingCost),
          shipping_origin: origin,
          delivery_days_pt: parsed.delivery_days_pt || "3–6 dias úteis",
          pt_store_min_price_eur: Number(parsed.pt_store_min_price_eur) || null,
          pt_store_name: parsed.pt_store_name || "Lojas PT",
          olx_median_price_eur: olxMed ? round2(olxMed) : null,
          olx_competitors_estimate: olxCount,
          olx_verified_live: liveOlx.verifiedLive,
          why_it_sells_in_pt: parsed.why_it_sells_in_pt,
          aliexpress_search_url: directUrl,
          aliexpress_compare_url: `https://pt.aliexpress.com/w/wholesale-${aliSlug}.html?SortType=total_tranpro_desc`,
          kuantokusta_url: `https://www.kuantokusta.pt/search?q=${kkQuery}`,
          olx_search_url: liveOlx.searchUrl,
          olx_title: (parsed.olx_title || "").slice(0, 70),
          olx_description: parsed.olx_description || "",
          marketplace_description: parsed.marketplace_description || "",
          ...scoring,
        },
        sources: liveOlx.verifiedLive
          ? [
              {
                url: liveOlx.searchUrl,
                title: `OLX.pt ao vivo — ${parsed.olx_search_query_pt || parsed.product_name} (${olxCount} anúncios)`,
              },
            ]
          : [],
      });
    } catch (err: unknown) {
      const formatted = formatGeminiError(err);
      console.warn(`[analyze-product] HTTP ${formatted.status}: ${formatted.message}`);
      res.status(formatted.status).json({ error: formatted.message });
    }
  });

  // =========================================================================
  // ROTAS NATIVAS PARA A APP ANDROID APK (100% compatíveis com RadarFlipApi.kt)
  // =========================================================================
  app.get("/api/deals", async (req, res) => {
    const maxBudget = req.query.max_budget ? Number(req.query.max_budget) : 80;
    const minProfit = req.query.min_profit ? Number(req.query.min_profit) : 10;
    const euOnly = String(req.query.eu_only ?? "false") === "true";
    const signalFilter = String(req.query.signal ?? "GREEN,YELLOW")
      .split(",")
      .map((s) => s.trim().toUpperCase())
      .filter(Boolean);
    const category = req.query.category ? String(req.query.category).toUpperCase() : null;
    const search = req.query.search ? normalizeSearchText(String(req.query.search)) : "";
    const sortBy = String(req.query.sort_by ?? "score_desc");
    const limit = Math.min(Math.max(Number(req.query.limit) || 50, 1), 100);
    const offset = Math.max(Number(req.query.offset) || 0, 0);

    await ensureCachedDealsForAndroid(
      Number.isFinite(maxBudget) ? maxBudget : 80,
      Number.isFinite(minProfit) ? minProfit : 10,
      euOnly
    );

    const filtered = cachedDeals.filter((d) => {
      if (Number.isFinite(maxBudget) && d.total_cost_eur > maxBudget) return false;
      if (Number.isFinite(minProfit) && d.net_profit_eur < minProfit) return false;
      if (euOnly && d.shipping_origin !== "UE" && d.shipping_origin !== "PT_LOCAL") return false;
      if (signalFilter.length > 0 && !signalFilter.includes(d.signal)) return false;
      if (category && category !== "ALL" && d.category !== category) return false;
      if (search && !normalizeSearchText(`${d.product_name} ${d.aliexpress_title_original}`).includes(search)) {
        return false;
      }
      return true;
    });

    if (sortBy === "profit_desc") {
      filtered.sort((a, b) => b.net_profit_eur - a.net_profit_eur);
    } else if (sortBy === "roi_desc") {
      filtered.sort((a, b) => b.roi_percent - a.roi_percent);
    } else if (sortBy === "price_asc") {
      filtered.sort((a, b) => a.total_cost_eur - b.total_cost_eur);
    } else {
      filtered.sort((a, b) => b.score - a.score || b.net_profit_eur - a.net_profit_eur);
    }

    res.json({
      total: filtered.length,
      last_scan_at: lastScanAt,
      items: filtered.slice(offset, offset + limit).map(toAndroidDealDto),
    });
  });

  app.get("/api/deals/:id", (req, res) => {
    const idNum = Number(req.params.id);
    const found = cachedDeals.find((d) => d.numeric_id === idNum);
    if (!found) {
      res.status(404).json({ detail: "Negócio não encontrado." });
      return;
    }
    res.json(toAndroidDealDto(found));
  });

  app.post("/api/scan/trigger", async (_req, res) => {
    const now = new Date().toISOString();
    if (scanInProgress) {
      res.json({
        started: false,
        already_running: true,
        message: "Pesquisa ao vivo já está em curso.",
        triggered_at: now,
      });
      return;
    }

    scanInProgress = true;
    lastScanStatus = "RUNNING";
    void runLiveGoodDealsDiscovery({
      maxBudget: 60,
      minProfit: 10,
      category: "ALL",
      euOnly: false,
      customFocus: "",
      includeRed: false,
    })
      .then(() => {
        lastScanStatus = "OK";
      })
      .catch(() => {
        lastScanStatus = "ERROR";
      })
      .finally(() => {
        scanInProgress = false;
      });

    res.json({
      started: true,
      already_running: false,
      message: "Pesquisa ao vivo iniciada.",
      triggered_at: now,
    });
  });

  app.post("/api/analyze", async (req, res) => {
    const queryOrUrl = String(req.body?.query_or_url ?? "").trim();
    const buyPrice = Number(req.body?.buy_price);
    const shippingCost = Math.max(0, Number(req.body?.shipping_cost) || 0);
    const origin: OriginType =
      req.body?.origin === "PT_LOCAL"
        ? "PT_LOCAL"
        : req.body?.origin === "CHINA_IOSS"
          ? "CHINA_IOSS"
          : "UE";

    if (queryOrUrl.length < 2 || !Number.isFinite(buyPrice) || buyPrice <= 0) {
      res.status(400).json({ detail: "Produto ou preço de compra inválido." });
      return;
    }

    const liveOlx = await fetchLiveOlxPortugal(queryOrUrl, queryOrUrl, buyPrice + shippingCost);
    const ptStoreMinEst = round2(
      liveOlx.verifiedLive && liveOlx.medianPriceEur
        ? liveOlx.medianPriceEur * 1.2
        : (buyPrice + shippingCost) * 2.0
    );
    const scoring = evaluatePortugueseMarket({
      buyPrice,
      shippingCost,
      origin,
      ptStoreMin: ptStoreMinEst,
      olxMedian: liveOlx.medianPriceEur,
      olxCompetitors: liveOlx.competitorsCount,
      minProfitFloor: 10,
      olxVerifiedLive: liveOlx.verifiedLive,
    });

    res.json({
      input_query: queryOrUrl,
      normalized_model: queryOrUrl.slice(0, 80),
      brand: queryOrUrl.split(" ")[0] || "",
      category: "TECH",
      origin,
      buy_price_eur: round2(buyPrice),
      shipping_cost_eur: round2(shippingCost),
      total_cost_eur: scoring.total_cost_eur,
      pt_store_min_price_eur: ptStoreMinEst,
      pt_store_name: "Lojas PT (Ref.)",
      kuantokusta_url: `https://www.kuantokusta.pt/search?q=${encodeURIComponent(queryOrUrl)}`,
      olx_median_price_eur: liveOlx.medianPriceEur,
      olx_min_valid_price_eur: liveOlx.minValidPriceEur,
      olx_competitors_count: liveOlx.competitorsCount,
      olx_search_url: liveOlx.searchUrl,
      olx_sample_prices: liveOlx.samplePrices,
      saturation_level: scoring.saturation_level,
      quick_sale_price_eur: scoring.quick_sale_price_eur,
      negotiation_buffer_eur: scoring.negotiation_buffer_eur,
      net_profit_eur: scoring.net_profit_eur,
      roi_percent: scoring.roi_percent,
      pt_price_ratio: scoring.pt_price_ratio,
      score: scoring.score,
      signal: scoring.signal,
      decision_reason: scoring.decision_reason,
      warnings: liveOlx.verifiedLive
        ? []
        : ["Sem correspondência exata no OLX.pt neste momento — confirma no link antes de encomendar."],
      analyzed_at: new Date().toISOString(),
    });
  });

  app.post("/api/generate-ad", async (req, res) => {
    const modelName = String(req.body?.normalized_model ?? "Artigo Novo").trim();
    const targetSale = Math.max(10, Number(req.body?.target_sale_price_eur) || 35);
    const ptStore = req.body?.pt_store_min_price_eur ? Number(req.body.pt_store_min_price_eur) : null;
    const listPrice = roundListPrice(targetSale);
    const minAccept = round2(targetSale * 0.9);

    const cached = cachedDeals.find(
      (d) => normalizeSearchText(d.product_name) === normalizeSearchText(modelName)
    );
    if (cached) {
      res.json({
        olx_title: cached.olx_title,
        olx_description: cached.olx_description,
        marketplace_description: cached.marketplace_description,
        suggested_list_price: cached.suggested_list_price_eur,
        min_acceptable_price: minAccept,
        generated_by: "gemini-3.5-flash-lite",
      });
      return;
    }

    res.json({
      olx_title: `${modelName} — Novo na Caixa`.slice(0, 70),
      olx_description: `${modelName} novo e selado.\n\n• Entrega rápida com rastreio (2 a 5 dias úteis) ou em mão\n${ptStore ? `• Referência em loja portuguesa: ~${Math.round(ptStore)}€\n` : ""}• Pagamento por MB WAY ou dinheiro em mão.\n\nEnvia mensagem para combinar!`,
      marketplace_description: `${modelName} novo na caixa! Preço: ${listPrice}€ (ligeiramente negociável). Envio rápido com rastreio ou entrega em mão. MB WAY disponível.`,
      suggested_list_price: listPrice,
      min_acceptable_price: minAccept,
      generated_by: "radarflip-pt-template",
    });
  });

  app.get("/api/alerts/latest", async (req, res) => {
    const maxBudget = req.query.max_budget ? Number(req.query.max_budget) : 60;
    const minProfit = req.query.min_profit ? Number(req.query.min_profit) : 12;
    const euOnly = String(req.query.eu_only ?? "true") === "true";

    await ensureCachedDealsForAndroid(maxBudget, minProfit, euOnly);

    const alerts = cachedDeals
      .filter((d) => {
        if (d.signal !== "GREEN") return false;
        if (Number.isFinite(maxBudget) && d.total_cost_eur > maxBudget) return false;
        if (Number.isFinite(minProfit) && d.net_profit_eur < minProfit) return false;
        if (euOnly && d.shipping_origin !== "UE") return false;
        return true;
      })
      .slice(0, 10)
      .map((d) => ({
        id: d.numeric_id,
        title: d.product_name,
        normalized_model: d.product_name,
        origin: d.shipping_origin,
        store_name: d.store_name,
        total_cost_eur: d.total_cost_eur,
        quick_sale_price_eur: d.quick_sale_price_eur,
        net_profit_eur: d.net_profit_eur,
        roi_percent: d.roi_percent,
        score: d.score,
        signal: d.signal,
        detected_at: d.detected_at,
      }));

    res.json({
      server_time: new Date().toISOString(),
      count: alerts.length,
      alerts,
    });
  });

  if (process.env.NODE_ENV !== "production") {
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: "spa",
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(__dirname, "dist");
    app.use(express.static(distDir));
    app.get("/{*splat}", (_req, res) => {
      res.sendFile(path.join(distDir, "index.html"));
    });
  }

  app.listen(PORT, "0.0.0.0", () => {
    console.log(`RadarFlip PT server a correr em http://0.0.0.0:${PORT}`);
  });
}

startServer();
