import { useCallback, useEffect, useRef, useState } from 'react';
import {
  AlertTriangle,
  BookmarkCheck,
  Check,
  Copy,
  ExternalLink,
  Flame,
  Loader2,
  Plus,
  RefreshCw,
  ScanSearch,
  SlidersHorizontal,
  Sparkles,
  Trash2,
  X,
} from 'lucide-react';

type OriginType = 'UE' | 'CHINA_IOSS' | 'PT_LOCAL';
type SignalType = 'GREEN' | 'YELLOW' | 'RED';
type ActiveTab = 'discover' | 'scanner' | 'prelist';

interface GroundedSource {
  url: string;
  title?: string;
}

interface DiscoveredProduct {
  id: string;
  product_name: string;
  store_name?: string;
  aliexpress_title_original?: string;
  aliexpress_image_url?: string | null;
  aliexpress_orders?: string | null;
  aliexpress_rating?: number | null;
  aliexpress_verified_live?: boolean;
  olx_verified_live?: boolean;
  category: string;
  aliexpress_price_eur: number;
  shipping_cost_eur: number;
  total_cost_eur: number;
  shipping_origin: OriginType;
  delivery_days_pt: string;
  pt_store_min_price_eur: number | null;
  pt_store_name: string;
  olx_median_price_eur: number | null;
  olx_competitors_estimate: number;
  saturation_level: 'LOW' | 'MEDIUM' | 'HIGH';
  quick_sale_price_eur: number;
  negotiation_buffer_eur: number;
  suggested_list_price_eur: number;
  net_profit_eur: number;
  roi_percent: number;
  pt_price_ratio: number | null;
  score: number;
  signal: SignalType;
  decision_reason: string;
  why_it_sells_in_pt: string;
  aliexpress_search_url: string;
  aliexpress_compare_url?: string;
  kuantokusta_url: string;
  olx_search_url: string;
  olx_title: string;
  olx_description: string;
  marketplace_description: string;
}

interface PreListedItem {
  id: string;
  name: string;
  imageUrl?: string | null;
  buyCost: number;
  targetSale: number;
  suggestedListPrice: number;
  sourceUrl: string;
  olxSearchUrl: string;
  olxTitle: string;
  olxDescription: string;
  marketplaceDescription?: string;
  status: 'Pré-Anunciado' | 'Encomendado' | 'Vendido';
  createdAt: string;
}

const STORAGE_KEY = 'radarflip_pt_prelist_v3';

function fmtEur(value: number | null): string {
  if (value === null || Number.isNaN(value)) return 'N/D';
  return `${value.toFixed(2).replace('.', ',')}€`;
}

function isSafeHttpUrl(url: string): boolean {
  try {
    const parsed = new URL(url.trim());
    return parsed.protocol === 'http:' || parsed.protocol === 'https:';
  } catch {
    return false;
  }
}

function signalMeta(signal: SignalType) {
  switch (signal) {
    case 'GREEN':
      return {
        label: 'EXCELENTE NEGÓCIO',
        short: 'TOP',
        text: 'text-emerald-400',
        border: 'border-emerald-500/40',
        bg: 'bg-emerald-500/15',
      };
    case 'YELLOW':
      return {
        label: 'PRÉ-ANÚNCIO (0€)',
        short: 'TESTAR',
        text: 'text-amber-400',
        border: 'border-amber-500/40',
        bg: 'bg-amber-500/15',
      };
    default:
      return {
        label: 'DESCARTADO',
        short: 'BAIXO',
        text: 'text-rose-400',
        border: 'border-rose-500/40',
        bg: 'bg-rose-500/15',
      };
  }
}

export default function App() {
  const [activeTab, setActiveTab] = useState<ActiveTab>('discover');

  // Filtros Mobile-First (Baixo Capital)
  const [maxBudget, setMaxBudget] = useState<number>(35);
  const [minProfit, setMinProfit] = useState<number>(12);
  const [category, setCategory] = useState<string>('ALL');
  const [euOnly, setEuOnly] = useState<boolean>(false);
  const [customFocus, setCustomFocus] = useState<string>('');
  const [showFilters, setShowFilters] = useState<boolean>(true);

  const [isSearching, setIsSearching] = useState<boolean>(false);
  const [isLoadingMore, setIsLoadingMore] = useState<boolean>(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [marketSummary, setMarketSummary] = useState<string>('');
  const [discardedCount, setDiscardedCount] = useState<number>(0);
  const [scannedCount, setScannedCount] = useState<number>(0);
  const [batchOffset, setBatchOffset] = useState<number>(0);
  const [hasMoreBatches, setHasMoreBatches] = useState<boolean>(true);
  const [totalNiches, setTotalNiches] = useState<number>(32);
  const [products, setProducts] = useState<DiscoveredProduct[]>([]);
  const [sources, setSources] = useState<GroundedSource[]>([]);
  const [activeSheetProduct, setActiveSheetProduct] = useState<DiscoveredProduct | null>(null);
  const [copiedKey, setCopiedKey] = useState<string | null>(null);

  // Scanner Manual (1 artigo específico)
  const [scanQuery, setScanQuery] = useState<string>('');
  const [scanBuyPrice, setScanBuyPrice] = useState<string>('24.90');
  const [scanShipping, setScanShipping] = useState<string>('0');
  const [scanOrigin, setScanOrigin] = useState<OriginType>('UE');
  const [isScanningOne, setIsScanningOne] = useState<boolean>(false);
  const [scanError, setScanError] = useState<string | null>(null);
  const [scannedProduct, setScannedProduct] = useState<DiscoveredProduct | null>(null);

  // Carteira de Pré-Anúncios (0€ Empatado)
  const [preListItems, setPreListItems] = useState<PreListedItem[]>(() => {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      return raw ? (JSON.parse(raw) as PreListedItem[]) : [];
    } catch {
      return [];
    }
  });

  useEffect(() => {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(preListItems));
    } catch {
      // ignora erro de quota
    }
  }, [preListItems]);

  const handleDiscover = useCallback(
    async (overrides?: {
      maxBudget?: number;
      minProfit?: number;
      category?: string;
      euOnly?: boolean;
      customFocus?: string;
      batchOffset?: number;
      append?: boolean;
    }) => {
      const isAppend = Boolean(overrides?.append);
      const nextOffset = overrides?.batchOffset ?? 0;

      if (isAppend) {
        setIsLoadingMore(true);
      } else {
        setIsSearching(true);
      }
      setSearchError(null);

      try {
        const excludeIds = isAppend ? products.map((p) => p.id) : [];
        const response = await fetch('/api/ai/discover-aliexpress', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            maxBudget: overrides?.maxBudget ?? maxBudget,
            minProfit: overrides?.minProfit ?? minProfit,
            category: overrides?.category ?? category,
            euOnly: overrides?.euOnly ?? euOnly,
            customFocus: overrides?.customFocus ?? customFocus,
            batchOffset: nextOffset,
            excludeIds,
          }),
        });
        const data = await response.json();
        if (!response.ok) {
          throw new Error(data.error || 'Erro ao pesquisar negócios.');
        }

        const incoming = Array.isArray(data.products) ? (data.products as DiscoveredProduct[]) : [];
        const incomingSources = Array.isArray(data.sources) ? (data.sources as GroundedSource[]) : [];

        setBatchOffset(Number(data.batch_offset) || nextOffset);
        setHasMoreBatches(Boolean(data.has_more_batches));
        if (Number(data.total_niches_available) > 0) {
          setTotalNiches(Number(data.total_niches_available));
        }

        if (isAppend) {
          setProducts((prev) => {
            const seen = new Set(prev.map((p) => p.id));
            const uniqueNew = incoming.filter((p) => !seen.has(p.id));
            return [...prev, ...uniqueNew];
          });
          setDiscardedCount((prev) => prev + (Number(data.discarded_false_deals_count) || 0));
          setScannedCount((prev) => prev + (Number(data.total_scanned_count) || incoming.length));
          setSources((prev) => {
            const seenUrls = new Set(prev.map((s) => s.url));
            const uniqueSrc = incomingSources.filter((s) => !seenUrls.has(s.url));
            return [...prev, ...uniqueSrc];
          });
          if (incoming.length > 0) {
            setMarketSummary(
              `Adicionados +${incoming.length} novos negócios reais de outros nichos da AliExpress PT.`
            );
          }
        } else {
          setMarketSummary(data.market_summary_pt || '');
          setDiscardedCount(Number(data.discarded_false_deals_count) || 0);
          setScannedCount(Number(data.total_scanned_count) || incoming.length);
          setProducts(incoming);
          setSources(incomingSources);
          if (incoming.length > 0) {
            setShowFilters(false);
          }
        }
      } catch (err) {
        setSearchError(err instanceof Error ? err.message : 'Erro de comunicação com o servidor.');
      } finally {
        setIsSearching(false);
        setIsLoadingMore(false);
      }
    },
    [maxBudget, minProfit, category, euOnly, customFocus, products],
  );

  // Carregar automaticamente bons negócios reais na primeira abertura
  const didAutoLoad = useRef(false);
  useEffect(() => {
    if (didAutoLoad.current) return;
    didAutoLoad.current = true;
    void handleDiscover({ maxBudget: 35, minProfit: 12, category: 'ALL', euOnly: false, customFocus: '' });
  }, [handleDiscover]);

  const handleScanSingleProduct = async () => {
    const cleanQuery = scanQuery.trim();
    const buy = parseFloat(scanBuyPrice.replace(',', '.'));
    const ship = parseFloat(scanShipping.replace(',', '.')) || 0;

    if (cleanQuery.length < 2 || Number.isNaN(buy) || buy <= 0) {
      setScanError('Indica o nome/link do artigo AliExpress e um preço de compra válido.');
      return;
    }

    setIsScanningOne(true);
    setScanError(null);
    setScannedProduct(null);

    try {
      const response = await fetch('/api/ai/analyze-product', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          query: cleanQuery,
          buyPrice: buy,
          shippingCost: ship,
          origin: scanOrigin,
          minProfit,
        }),
      });
      const data = await response.json();
      if (!response.ok) {
        throw new Error(data.error || 'Erro ao validar o artigo em Portugal.');
      }
      setScannedProduct(data.product ?? null);
    } catch (err) {
      setScanError(err instanceof Error ? err.message : 'Erro ao comunicar com o servidor.');
    } finally {
      setIsScanningOne(false);
    }
  };

  const handleCopy = async (key: string, text: string) => {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedKey(key);
      setTimeout(() => setCopiedKey(null), 1800);
    } catch {
      setCopiedKey(null);
    }
  };

  const saveProductToPreList = (product: DiscoveredProduct) => {
    const exists = preListItems.some(
      (item) => item.name.toLowerCase() === product.product_name.toLowerCase(),
    );
    if (!exists) {
      const entry: PreListedItem = {
        id: `${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
        name: product.product_name,
        imageUrl: product.aliexpress_image_url,
        buyCost: product.total_cost_eur,
        targetSale: product.quick_sale_price_eur,
        suggestedListPrice: product.suggested_list_price_eur,
        sourceUrl: product.aliexpress_search_url,
        olxSearchUrl: product.olx_search_url,
        olxTitle: product.olx_title,
        olxDescription: product.olx_description,
        marketplaceDescription: product.marketplace_description,
        status: 'Pré-Anunciado',
        createdAt: new Date().toLocaleDateString('pt-PT'),
      };
      setPreListItems((prev) => [entry, ...prev]);
    }
    setActiveSheetProduct(null);
    setActiveTab('prelist');
  };

  const advancePreListStatus = (id: string) => {
    setPreListItems((prev) =>
      prev.map((item) => {
        if (item.id !== id) return item;
        const next =
          item.status === 'Pré-Anunciado'
            ? 'Encomendado'
            : item.status === 'Encomendado'
              ? 'Vendido'
              : 'Vendido';
        return { ...item, status: next };
      }),
    );
  };

  const removePreListItem = (id: string) => {
    setPreListItems((prev) => prev.filter((item) => item.id !== id));
  };

  const capitalEmpatado = preListItems
    .filter((i) => i.status === 'Encomendado')
    .reduce((acc, i) => acc + i.buyCost, 0);

  const potentialProfit = preListItems
    .filter((i) => i.status !== 'Vendido')
    .reduce((acc, i) => acc + Math.max(0, i.targetSale - i.buyCost), 0);

  const renderMobileDealCard = (item: DiscoveredProduct) => {
    const meta = signalMeta(item.signal);

    return (
      <article
        key={item.id}
        className="rounded-2xl border border-slate-800/90 bg-[#111827] overflow-hidden shadow-sm active:border-slate-700 transition-colors"
      >
        <div className="p-4 space-y-3.5">
          {/* Topo: Foto Real + Título + Pontuação */}
          <div className="flex items-start gap-3.5">
            {item.aliexpress_image_url && isSafeHttpUrl(item.aliexpress_image_url) ? (
              <a
                href={item.aliexpress_search_url}
                target="_blank"
                rel="noopener noreferrer"
                className="shrink-0 overflow-hidden rounded-xl border border-slate-800 bg-[#0B0F17]"
              >
                <img
                  src={item.aliexpress_image_url}
                  alt={item.product_name}
                  loading="lazy"
                  referrerPolicy="no-referrer"
                  className="h-20 w-20 object-cover"
                />
              </a>
            ) : (
              <div className="flex h-20 w-20 shrink-0 items-center justify-center rounded-xl border border-slate-800 bg-[#0B0F17] text-emerald-400">
                <Flame className="h-6 w-6" />
              </div>
            )}

            <div className="min-w-0 flex-1">
              <div className="flex items-center justify-between gap-2">
                <span
                  className={`inline-flex items-center rounded-md border px-2 py-0.5 text-[10px] font-bold tracking-wide ${meta.border} ${meta.bg} ${meta.text}`}
                >
                  {meta.label}
                </span>
                <span className={`font-mono text-xs font-bold tabular-nums ${meta.text}`}>
                  {item.score}/100
                </span>
              </div>

              <h3 className="mt-1.5 text-[15px] font-bold leading-snug text-white line-clamp-2">
                {item.product_name}
              </h3>

              <div className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-0.5 text-[11px] text-slate-400">
                <span>{item.shipping_origin === 'UE' ? 'UE / 0€ Alfândega' : 'Choice IOSS'}</span>
                {item.aliexpress_orders && (
                  <>
                    <span aria-hidden="true">·</span>
                    <span className="text-slate-300">{item.aliexpress_orders}</span>
                  </>
                )}
                {item.aliexpress_rating && (
                  <>
                    <span aria-hidden="true">·</span>
                    <span className="text-amber-300">★ {item.aliexpress_rating.toFixed(1)}</span>
                  </>
                )}
              </div>
            </div>
          </div>

          {/* Barra de Números Reais (Compra -> OLX -> Lucro) */}
          <div className="grid grid-cols-3 gap-2 rounded-xl border border-slate-800/80 bg-[#0B0F17] p-3">
            <div>
              <div className="text-[10px] font-medium uppercase tracking-wider text-slate-400 truncate">
                {item.store_name || 'AliExpress PT'}
              </div>
              <div className="mt-0.5 font-mono text-sm font-bold tabular-nums text-white">
                {fmtEur(item.total_cost_eur)}
              </div>
              <div className="text-[10px] text-slate-500">Preço real</div>
            </div>

            <div className="border-l border-slate-800/80 pl-2.5">
              <div className="text-[10px] font-medium uppercase tracking-wider text-slate-400">
                OLX.pt {item.olx_verified_live ? 'Vivo' : 'Ref.'}
              </div>
              <div className="mt-0.5 font-mono text-sm font-bold tabular-nums text-slate-200">
                {fmtEur(item.olx_median_price_eur)}
              </div>
              <div className="text-[10px] text-slate-500">
                {item.olx_verified_live
                  ? `${item.olx_competitors_estimate} anúncios`
                  : 'Baixa concor.'}
              </div>
            </div>

            <div className="border-l border-slate-800/80 pl-2.5">
              <div className="text-[10px] font-medium uppercase tracking-wider text-emerald-400/90">
                Lucro Líq.
              </div>
              <div className={`mt-0.5 font-mono text-base font-extrabold tabular-nums ${meta.text}`}>
                +{fmtEur(item.net_profit_eur)}
              </div>
              <div className="font-mono text-[10px] text-emerald-300/80">
                {item.roi_percent >= 100
                  ? `${((item.total_cost_eur + item.net_profit_eur) / Math.max(0.01, item.total_cost_eur)).toFixed(1).replace('.', ',')}x · ROI ${item.roi_percent.toFixed(0)}%`
                  : `ROI ${item.roi_percent.toFixed(0)}%`}
              </div>
            </div>
          </div>

          <p className="text-xs leading-relaxed text-slate-300">{item.why_it_sells_in_pt}</p>

          {/* Ações ergonómicas para o polegar (min 44px) */}
          <div className="grid grid-cols-12 gap-2 pt-0.5">
            <button
              type="button"
              onClick={() => setActiveSheetProduct(item)}
              className="col-span-7 flex min-h-[44px] items-center justify-center gap-1.5 rounded-xl bg-emerald-600 px-3 text-xs font-bold text-white active:scale-[0.98] transition-transform hover:bg-emerald-500"
            >
              <Sparkles className="h-4 w-4 shrink-0" />
              <span>Ver Anúncio ({item.suggested_list_price_eur}€)</span>
            </button>

            <a
              href={item.aliexpress_search_url}
              target="_blank"
              rel="noopener noreferrer"
              className="col-span-5 flex min-h-[44px] items-center justify-center gap-1.5 rounded-xl border border-slate-700 bg-[#0B0F17] px-3 text-xs font-semibold text-slate-200 active:scale-[0.98] transition-transform hover:bg-slate-800"
            >
              <ExternalLink className="h-3.5 w-3.5 shrink-0 text-emerald-400" />
              <span className="truncate">Ver AliExpress</span>
            </a>
          </div>
        </div>
      </article>
    );
  };

  return (
    <div className="min-h-screen bg-[#0B0F17] text-slate-100 pb-24 md:pb-12">
      {/* Compact Sticky Native App Bar (56px) */}
      <header className="sticky top-0 z-30 h-14 border-b border-slate-800/80 bg-[#0B0F17]/92 backdrop-blur-md">
        <div className="mx-auto flex h-full max-w-6xl items-center justify-between gap-3 px-4 sm:px-6">
          <div className="flex items-center gap-2.5 min-w-0">
            <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-emerald-500/15 border border-emerald-500/40 text-emerald-400">
              <Flame className="h-4 w-4" />
            </div>
            <div className="min-w-0">
              <div className="text-sm font-bold tracking-tight text-white truncate">
                RadarFlip PT
              </div>
              <div className="text-[10px] text-slate-400 truncate">
                AliExpress PT + OLX.pt Ao Vivo
              </div>
            </div>
          </div>

          {/* Desktop Inline Tabs */}
          <nav className="hidden md:flex items-center gap-6 text-sm font-medium text-slate-400">
            {(
              [
                ['discover', 'Bons Negócios'],
                ['scanner', 'Validar Artigo'],
                ['prelist', `Pré-Anúncios (${preListItems.length})`],
              ] as Array<[ActiveTab, string]>
            ).map(([tab, label]) => (
              <button
                key={tab}
                type="button"
                onClick={() => setActiveTab(tab)}
                className={`py-1 transition-colors whitespace-nowrap ${
                  activeTab === tab
                    ? 'text-white border-b-2 border-emerald-400'
                    : 'hover:text-slate-200'
                }`}
              >
                {label}
              </button>
            ))}
          </nav>

          {/* Right Quick Action */}
          <div className="flex items-center gap-1.5 shrink-0">
            <button
              type="button"
              onClick={() => setActiveTab('prelist')}
              className="hidden sm:inline-flex items-center gap-1.5 rounded-lg border border-slate-800 bg-[#111827] px-2.5 py-1.5 font-mono text-[11px] font-semibold text-emerald-400"
            >
              {fmtEur(capitalEmpatado)} empatado
            </button>
            <button
              type="button"
              onClick={() => {
                setActiveTab('discover');
                void handleDiscover();
              }}
              disabled={isSearching}
              aria-label="Atualizar bons negócios"
              className="flex h-10 w-10 items-center justify-center rounded-xl border border-slate-800 bg-[#111827] text-emerald-400 active:scale-95 transition-transform hover:bg-slate-800 disabled:opacity-50"
            >
              <RefreshCw className={`h-4 w-4 ${isSearching ? 'animate-spin' : ''}`} />
            </button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-6xl px-4 py-4 sm:px-6 sm:py-6">
        {/* ==================== TAB 1: BONS NEGÓCIOS ==================== */}
        {activeTab === 'discover' && (
          <div className="space-y-4">
            {/* Barra Resumo + Botão Filtros */}
            <div className="flex items-center justify-between gap-2">
              <div className="min-w-0">
                <h1 className="text-lg font-bold tracking-tight text-white sm:text-xl">
                  Bons Negócios em Portugal
                </h1>
                <p className="text-xs text-slate-400 truncate">
                  {products.length > 0
                    ? `${products.length} oportunidades reais · ${discardedCount} falsos negócios eliminados`
                    : `Orçamento até ${maxBudget}€ · Lucro mínimo ${minProfit}€+`}
                </p>
              </div>
              <button
                type="button"
                onClick={() => setShowFilters((v) => !v)}
                className="flex min-h-[40px] shrink-0 items-center gap-1.5 rounded-xl border border-slate-700 bg-[#111827] px-3 text-xs font-semibold text-slate-200 active:scale-95 transition-transform"
              >
                <SlidersHorizontal className="h-3.5 w-3.5 text-emerald-400" />
                <span>{showFilters ? 'Ocultar' : 'Filtros'}</span>
              </button>
            </div>

            {/* Painel de Filtros Mobile-First */}
            {showFilters && (
              <section className="rounded-2xl border border-slate-800 bg-[#111827] p-4 space-y-4">
                <div>
                  <div className="flex items-center justify-between text-xs font-medium text-slate-400 mb-2">
                    <span>Orçamento Máximo por Artigo</span>
                    <span className="font-mono font-bold text-emerald-400">Até {maxBudget}€</span>
                  </div>
                  <div className="flex gap-1.5 overflow-x-auto pb-1">
                    {[10, 15, 25, 35, 50, 80, 120].map((val) => (
                      <button
                        key={val}
                        type="button"
                        onClick={() => {
                          setMaxBudget(val);
                          if (val <= 10 && minProfit > 6) setMinProfit(5);
                          else if (val <= 15 && minProfit > 8) setMinProfit(8);
                        }}
                        className={`min-h-[40px] shrink-0 rounded-xl px-3.5 font-mono text-xs font-bold tabular-nums transition-colors ${
                          maxBudget === val
                            ? 'bg-emerald-600 text-white'
                            : 'border border-slate-700/90 bg-[#0B0F17] text-slate-300'
                        }`}
                      >
                        {val === 10 ? '10€ (2x+)' : `${val}€`}
                      </button>
                    ))}
                  </div>
                </div>

                <div>
                  <div className="text-xs font-medium text-slate-400 mb-2">Categoria</div>
                  <div className="flex gap-1.5 overflow-x-auto pb-1">
                    {[
                      ['ALL', 'Todas'],
                      ['AUTO', 'Auto'],
                      ['TECH', 'Tech'],
                      ['TOOLS', 'Ferramentas'],
                      ['HOME', 'Casa'],
                    ].map(([code, label]) => (
                      <button
                        key={code}
                        type="button"
                        onClick={() => setCategory(code)}
                        className={`min-h-[40px] shrink-0 rounded-xl px-3.5 text-xs font-semibold transition-colors ${
                          category === code
                            ? 'bg-slate-200 text-slate-950'
                            : 'border border-slate-700/90 bg-[#0B0F17] text-slate-300'
                        }`}
                      >
                        {label}
                      </button>
                    ))}
                  </div>
                </div>

                <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                  <div>
                    <div className="text-xs font-medium text-slate-400 mb-2">
                      Lucro Líquido Mínimo (€)
                    </div>
                    <div className="grid grid-cols-4 gap-1.5">
                      {[5, 8, 12, 20].map((val) => (
                        <button
                          key={val}
                          type="button"
                          onClick={() => setMinProfit(val)}
                          className={`min-h-[40px] rounded-xl font-mono text-xs font-bold tabular-nums transition-colors ${
                            minProfit === val
                              ? 'bg-slate-700 text-white border border-slate-500'
                              : 'border border-slate-700/90 bg-[#0B0F17] text-slate-300'
                          }`}
                        >
                          {val}€+
                        </button>
                      ))}
                    </div>
                  </div>

                  <div>
                    <div className="text-xs font-medium text-slate-400 mb-2">
                      Pesquisa Livre Opcional
                    </div>
                    <input
                      type="text"
                      value={customFocus}
                      onChange={(e) => setCustomFocus(e.target.value)}
                      placeholder="Ex.: arrancador, camera solar, laser..."
                      className="h-10 w-full rounded-xl border border-slate-700 bg-[#0B0F17] px-3 text-sm text-white placeholder:text-slate-500 focus:border-emerald-500 focus:outline-none"
                    />
                  </div>
                </div>

                <label className="flex min-h-[40px] items-center gap-2.5 text-xs text-slate-300 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={euOnly}
                    onChange={(e) => setEuOnly(e.target.checked)}
                    className="h-4 w-4 accent-emerald-500"
                  />
                  <span>Priorizar Armazém UE / Espanha (entrega 3–6 dias, zero alfândega)</span>
                </label>

                <button
                  type="button"
                  onClick={() => void handleDiscover()}
                  disabled={isSearching}
                  className="flex h-12 w-full items-center justify-center gap-2 rounded-xl bg-emerald-600 px-4 text-sm font-bold text-white shadow-lg shadow-emerald-950/40 active:scale-[0.98] transition-transform hover:bg-emerald-500 disabled:opacity-50"
                >
                  {isSearching ? (
                    <Loader2 className="h-4 w-4 animate-spin" />
                  ) : (
                    <Sparkles className="h-4 w-4" />
                  )}
                  <span>
                    {isSearching
                      ? 'A filtrar bons negócios na AliExpress PT + OLX...'
                      : 'Encontrar Bons Negócios Agora'}
                  </span>
                </button>
              </section>
            )}

            {searchError && (
              <div className="flex items-start gap-3 rounded-2xl border border-rose-500/40 bg-rose-500/10 p-4 text-xs text-rose-200">
                <AlertTriangle className="h-5 w-5 text-rose-400 shrink-0" />
                <div>{searchError}</div>
              </div>
            )}

            {isSearching && (
              <div className="rounded-2xl border border-slate-800 bg-[#111827] p-8 text-center space-y-3">
                <Loader2 className="mx-auto h-7 w-7 animate-spin text-emerald-400" />
                <div className="text-sm font-bold text-white">
                  A analisar artigos reais na AliExpress PT e no OLX.pt...
                </div>
                <p className="text-xs text-slate-400">
                  Os falsos negócios com margem fraca são descartados automaticamente. Só te
                  mostramos os vencedores prontos a pré-anunciar.
                </p>
              </div>
            )}

            {!isSearching && products.length === 0 && !searchError && (
              <div className="rounded-2xl border border-slate-800 bg-[#111827] p-6 text-center space-y-3">
                <div className="text-sm font-bold text-white">
                  Sem negócios acima de {minProfit}€ de lucro neste filtro
                </div>
                <p className="text-xs text-slate-400">
                  {marketSummary ||
                    `Foram verificados ${scannedCount} artigos reais e ${discardedCount} falsos negócios foram eliminados. Experimenta aumentar o orçamento para 50€ ou baixar o lucro mínimo para 10€.`}
                </p>
                <div className="flex justify-center gap-2 pt-1">
                  <button
                    type="button"
                    onClick={() => {
                      setMaxBudget(50);
                      setMinProfit(10);
                      void handleDiscover({ maxBudget: 50, minProfit: 10 });
                    }}
                    className="min-h-[44px] rounded-xl bg-emerald-600 px-4 text-xs font-bold text-white"
                  >
                    Pesquisar Até 50€ (10€+ Lucro)
                  </button>
                </div>
              </div>
            )}

            {!isSearching && products.length > 0 && (
              <div className="space-y-4">
                {marketSummary && (
                  <div className="rounded-2xl border border-emerald-500/25 bg-emerald-500/5 px-4 py-3 text-xs leading-relaxed text-emerald-200/90">
                    {marketSummary}
                  </div>
                )}

                <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
                  {products.map((item) => renderMobileDealCard(item))}
                </div>

                {/* Botão para carregar continuamente mais nichos e mais artigos reais da AliExpress PT */}
                {hasMoreBatches && (
                  <button
                    type="button"
                    onClick={() =>
                      void handleDiscover({
                        batchOffset: batchOffset + 1,
                        append: true,
                      })
                    }
                    disabled={isLoadingMore}
                    className="flex min-h-[50px] w-full items-center justify-center gap-2 rounded-2xl border border-emerald-500/40 bg-emerald-500/10 px-4 text-sm font-bold text-emerald-300 active:scale-[0.99] transition-transform hover:bg-emerald-500/20 disabled:opacity-50"
                  >
                    {isLoadingMore ? (
                      <Loader2 className="h-4 w-4 animate-spin" />
                    ) : (
                      <Plus className="h-4 w-4" />
                    )}
                    <span>
                      {isLoadingMore
                        ? 'A explorar novos nichos na AliExpress PT + OLX.pt...'
                        : `Carregar Mais Artigos Diferentes (${totalNiches} nichos disponíveis)`}
                    </span>
                  </button>
                )}

                {sources.length > 0 && (
                  <details className="rounded-2xl border border-slate-800 bg-[#111827] px-4 py-3">
                    <summary className="cursor-pointer text-xs font-semibold text-slate-300">
                      Fontes Reais Consultadas Ao Vivo ({sources.length})
                    </summary>
                    <div className="mt-3 flex flex-col gap-2 text-xs">
                      {sources.map((src) => (
                        <a
                          key={src.url}
                          href={src.url}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="inline-flex items-center gap-1.5 text-slate-400 hover:text-emerald-400 truncate"
                        >
                          <ExternalLink className="h-3 w-3 shrink-0" />
                          <span className="truncate">{src.title || src.url}</span>
                        </a>
                      ))}
                    </div>
                  </details>
                )}
              </div>
            )}
          </div>
        )}

        {/* ==================== TAB 2: VALIDAR ARTIGO ==================== */}
        {activeTab === 'scanner' && (
          <div className="space-y-4 max-w-2xl mx-auto">
            <div>
              <h1 className="text-lg font-bold text-white">Validar Artigo da AliExpress</h1>
              <p className="text-xs text-slate-400 mt-0.5">
                Cola qualquer produto ou link que encontraste barato para validar no OLX.pt e gerar
                o pré-anúncio PT-PT.
              </p>
            </div>

            <div className="rounded-2xl border border-slate-800 bg-[#111827] p-4 space-y-3.5">
              <div>
                <label className="block text-xs font-medium text-slate-400 mb-1.5">
                  Nome do Produto ou Link AliExpress
                </label>
                <input
                  type="text"
                  value={scanQuery}
                  onChange={(e) => setScanQuery(e.target.value)}
                  placeholder="Ex.: Arrancador carro 2000A ou link da AliExpress..."
                  className="h-12 w-full rounded-xl border border-slate-700 bg-[#0B0F17] px-3.5 text-sm text-white placeholder:text-slate-500 focus:border-emerald-500 focus:outline-none"
                />
              </div>

              <div className="grid grid-cols-3 gap-2.5">
                <div>
                  <label className="block text-xs font-medium text-slate-400 mb-1.5">
                    Compra (€)
                  </label>
                  <input
                    type="number"
                    step="0.01"
                    min="0"
                    value={scanBuyPrice}
                    onChange={(e) => setScanBuyPrice(e.target.value)}
                    className="h-12 w-full rounded-xl border border-slate-700 bg-[#0B0F17] px-3 font-mono text-sm tabular-nums text-white focus:border-emerald-500 focus:outline-none"
                  />
                </div>
                <div>
                  <label className="block text-xs font-medium text-slate-400 mb-1.5">
                    Portes (€)
                  </label>
                  <input
                    type="number"
                    step="0.01"
                    min="0"
                    value={scanShipping}
                    onChange={(e) => setScanShipping(e.target.value)}
                    className="h-12 w-full rounded-xl border border-slate-700 bg-[#0B0F17] px-3 font-mono text-sm tabular-nums text-white focus:border-emerald-500 focus:outline-none"
                  />
                </div>
                <div>
                  <label className="block text-xs font-medium text-slate-400 mb-1.5">Origem</label>
                  <select
                    value={scanOrigin}
                    onChange={(e) => setScanOrigin(e.target.value as OriginType)}
                    className="h-12 w-full rounded-xl border border-slate-700 bg-[#0B0F17] px-2.5 text-xs font-semibold text-white focus:border-emerald-500 focus:outline-none"
                  >
                    <option value="UE">UE / ES</option>
                    <option value="CHINA_IOSS">China IOSS</option>
                    <option value="PT_LOCAL">Loja PT</option>
                  </select>
                </div>
              </div>

              <button
                type="button"
                onClick={() => void handleScanSingleProduct()}
                disabled={isScanningOne}
                className="flex h-12 w-full items-center justify-center gap-2 rounded-xl bg-emerald-600 px-4 text-sm font-bold text-white active:scale-[0.98] transition-transform hover:bg-emerald-500 disabled:opacity-50"
              >
                {isScanningOne ? (
                  <Loader2 className="h-4 w-4 animate-spin" />
                ) : (
                  <ScanSearch className="h-4 w-4" />
                )}
                <span>
                  {isScanningOne ? 'A validar no OLX.pt...' : 'Validar Margem & Gerar Anúncio'}
                </span>
              </button>

              {scanError && <p className="text-xs text-rose-400">{scanError}</p>}
            </div>

            {scannedProduct && renderMobileDealCard(scannedProduct)}
          </div>
        )}

        {/* ==================== TAB 3: PRÉ-ANÚNCIOS (0€ EMPATADO) ==================== */}
        {activeTab === 'prelist' && (
          <div className="space-y-4 max-w-3xl mx-auto">
            <div>
              <h1 className="text-lg font-bold text-white">Carteira de Pré-Anúncios</h1>
              <p className="text-xs text-slate-400 mt-0.5">
                Publica no OLX / Facebook com 0€ empatado e só encomenda na AliExpress quando
                tiveres interessados reais.
              </p>
            </div>

            <div className="grid grid-cols-3 gap-2.5">
              <div className="rounded-2xl border border-slate-800 bg-[#111827] p-3.5">
                <div className="text-[10px] uppercase tracking-wider text-slate-400">
                  Pré-Anúncios
                </div>
                <div className="mt-1 font-mono text-xl font-bold text-white">
                  {preListItems.length}
                </div>
              </div>
              <div className="rounded-2xl border border-slate-800 bg-[#111827] p-3.5">
                <div className="text-[10px] uppercase tracking-wider text-slate-400">Empatado</div>
                <div className="mt-1 font-mono text-xl font-bold text-amber-400">
                  {fmtEur(capitalEmpatado)}
                </div>
              </div>
              <div className="rounded-2xl border border-slate-800 bg-[#111827] p-3.5">
                <div className="text-[10px] uppercase tracking-wider text-slate-400">Lucro Est.</div>
                <div className="mt-1 font-mono text-xl font-bold text-emerald-400">
                  +{fmtEur(potentialProfit)}
                </div>
              </div>
            </div>

            {preListItems.length === 0 ? (
              <div className="rounded-2xl border border-slate-800 bg-[#111827] p-8 text-center space-y-3">
                <p className="text-sm text-slate-300">
                  Ainda não guardaste nenhum pré-anúncio.
                </p>
                <button
                  type="button"
                  onClick={() => setActiveTab('discover')}
                  className="min-h-[44px] rounded-xl bg-emerald-600 px-5 text-xs font-bold text-white"
                >
                  Ver Bons Negócios
                </button>
              </div>
            ) : (
              <div className="space-y-3">
                {preListItems.map((item) => (
                  <div
                    key={item.id}
                    className="rounded-2xl border border-slate-800 bg-[#111827] p-4 space-y-3"
                  >
                    <div className="flex items-start justify-between gap-3">
                      <div className="min-w-0 flex-1">
                        <div className="flex items-center gap-2 text-[11px]">
                          <span
                            className={`font-bold ${
                              item.status === 'Vendido'
                                ? 'text-emerald-400'
                                : item.status === 'Encomendado'
                                  ? 'text-amber-400'
                                  : 'text-sky-400'
                            }`}
                          >
                            {item.status}
                          </span>
                          <span className="text-slate-500">·</span>
                          <span className="text-slate-400">Anunciar a {item.suggestedListPrice}€</span>
                        </div>
                        <div className="mt-1 text-sm font-bold text-white">{item.name}</div>
                        <div className="mt-1 font-mono text-xs text-slate-400">
                          Compra {fmtEur(item.buyCost)} · Lucro{' '}
                          <span className="font-bold text-emerald-400">
                            +{fmtEur(item.targetSale - item.buyCost)}
                          </span>
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={() => removePreListItem(item.id)}
                        aria-label="Eliminar"
                        className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl text-slate-400 hover:bg-slate-800 hover:text-rose-400"
                      >
                        <Trash2 className="h-4 w-4" />
                      </button>
                    </div>

                    <div className="grid grid-cols-2 gap-2">
                      <button
                        type="button"
                        onClick={() =>
                          handleCopy(
                            `pre-${item.id}`,
                            `${item.olxTitle}\n\n${item.olxDescription}`,
                          )
                        }
                        className="flex min-h-[42px] items-center justify-center gap-1.5 rounded-xl border border-slate-700 bg-[#0B0F17] text-xs font-semibold text-slate-200"
                      >
                        {copiedKey === `pre-${item.id}` ? (
                          <Check className="h-3.5 w-3.5 text-emerald-400" />
                        ) : (
                          <Copy className="h-3.5 w-3.5" />
                        )}
                        <span>{copiedKey === `pre-${item.id}` ? 'Copiado!' : 'Copiar Anúncio'}</span>
                      </button>

                      {isSafeHttpUrl(item.sourceUrl) && (
                        <a
                          href={item.sourceUrl}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="flex min-h-[42px] items-center justify-center gap-1.5 rounded-xl border border-emerald-500/40 bg-emerald-500/10 text-xs font-semibold text-emerald-300"
                        >
                          <ExternalLink className="h-3.5 w-3.5" />
                          <span>Comprar AliExpress</span>
                        </a>
                      )}
                    </div>

                    {item.status !== 'Vendido' && (
                      <button
                        type="button"
                        onClick={() => advancePreListStatus(item.id)}
                        className="flex min-h-[42px] w-full items-center justify-center rounded-xl bg-slate-800 text-xs font-semibold text-white active:scale-[0.99]"
                      >
                        {item.status === 'Pré-Anunciado'
                          ? 'Tenho Interessado -> Marcar Encomendado'
                          : 'Venda Concluída -> Marcar Vendido'}
                      </button>
                    )}
                  </div>
                ))}
              </div>
            )}
          </div>
        )}

      </main>

      {/* ==================== BOTTOM SHEET: PRÉ-ANÚNCIO PT-PT ==================== */}
      {activeSheetProduct && (
        <div
          className="fixed inset-0 z-50 flex items-end justify-center bg-black/70 backdrop-blur-sm sm:items-center sm:p-4"
          onClick={() => setActiveSheetProduct(null)}
        >
          <div
            className="flex max-h-[88vh] w-full max-w-xl flex-col rounded-t-3xl border border-slate-800 bg-[#111827] sm:rounded-3xl"
            onClick={(e) => e.stopPropagation()}
          >
            {/* Drag Handle */}
            <div className="mx-auto mt-2.5 mb-1 h-1.5 w-10 rounded-full bg-slate-700 sm:hidden" />

            <div className="flex items-start justify-between gap-3 border-b border-slate-800 px-5 py-3.5">
              <div className="min-w-0">
                <div className="text-[11px] font-bold text-emerald-400">
                  PRÉ-ANÚNCIO PT-PT · ANUNCIAR A {activeSheetProduct.suggested_list_price_eur}€
                </div>
                <h2 className="mt-0.5 text-sm font-bold text-white truncate">
                  {activeSheetProduct.product_name}
                </h2>
              </div>
              <button
                type="button"
                onClick={() => setActiveSheetProduct(null)}
                aria-label="Fechar"
                className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-slate-800 text-slate-300"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <div className="flex-1 overflow-y-auto px-5 py-4 space-y-4">
              <div className="grid grid-cols-3 gap-2 rounded-xl border border-slate-800 bg-[#0B0F17] p-3 text-center">
                <div>
                  <div className="text-[10px] text-slate-400">AliExpress</div>
                  <div className="font-mono text-sm font-bold text-white">
                    {fmtEur(activeSheetProduct.total_cost_eur)}
                  </div>
                </div>
                <div>
                  <div className="text-[10px] text-slate-400">Publicar a</div>
                  <div className="font-mono text-sm font-bold text-emerald-400">
                    {activeSheetProduct.suggested_list_price_eur}€
                  </div>
                </div>
                <div>
                  <div className="text-[10px] text-slate-400">Lucro Líq.</div>
                  <div className="font-mono text-sm font-bold text-emerald-400">
                    +{fmtEur(activeSheetProduct.net_profit_eur)}
                  </div>
                </div>
              </div>

              {[
                {
                  key: 'sheet-title',
                  label: 'Título OLX.pt',
                  text: activeSheetProduct.olx_title,
                },
                {
                  key: 'sheet-olx',
                  label: 'Descrição OLX.pt',
                  text: activeSheetProduct.olx_description,
                },
                {
                  key: 'sheet-fb',
                  label: 'Descrição Facebook Marketplace',
                  text: activeSheetProduct.marketplace_description,
                },
              ].map((block) => (
                <div key={block.key}>
                  <div className="mb-1.5 flex items-center justify-between">
                    <span className="text-xs font-semibold text-slate-300">{block.label}</span>
                    <button
                      type="button"
                      onClick={() => handleCopy(block.key, block.text)}
                      className="inline-flex min-h-[34px] items-center gap-1.5 rounded-lg border border-slate-700 bg-[#0B0F17] px-3 text-xs font-semibold text-slate-200"
                    >
                      {copiedKey === block.key ? (
                        <Check className="h-3.5 w-3.5 text-emerald-400" />
                      ) : (
                        <Copy className="h-3.5 w-3.5" />
                      )}
                      <span>{copiedKey === block.key ? 'Copiado!' : 'Copiar'}</span>
                    </button>
                  </div>
                  <pre className="whitespace-pre-wrap rounded-xl border border-slate-800 bg-[#0B0F17] p-3 font-sans text-xs leading-relaxed text-slate-200">
                    {block.text}
                  </pre>
                </div>
              ))}

              <div className="grid grid-cols-2 gap-2 pt-1 sm:grid-cols-4">
                <a
                  href={activeSheetProduct.aliexpress_search_url}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="flex min-h-[42px] items-center justify-center gap-1 rounded-xl border border-emerald-500/40 bg-emerald-500/10 text-[11px] font-bold text-emerald-300"
                >
                  <ExternalLink className="h-3.5 w-3.5" />
                  <span>Abrir {activeSheetProduct.store_name || 'Oferta'}</span>
                </a>
                {activeSheetProduct.aliexpress_compare_url && (
                  <a
                    href={activeSheetProduct.aliexpress_compare_url}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="flex min-h-[42px] items-center justify-center gap-1 rounded-xl border border-slate-700 bg-[#0B0F17] text-[11px] font-semibold text-slate-200"
                  >
                    <ExternalLink className="h-3.5 w-3.5" />
                    <span>AliExpress</span>
                  </a>
                )}
                <a
                  href={activeSheetProduct.olx_search_url}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="flex min-h-[42px] items-center justify-center gap-1 rounded-xl border border-slate-700 bg-[#0B0F17] text-[11px] font-semibold text-slate-200"
                >
                  <ExternalLink className="h-3.5 w-3.5" />
                  <span>OLX.pt</span>
                </a>
                <a
                  href={activeSheetProduct.kuantokusta_url}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="flex min-h-[42px] items-center justify-center gap-1 rounded-xl border border-slate-700 bg-[#0B0F17] text-[11px] font-semibold text-slate-200"
                >
                  <ExternalLink className="h-3.5 w-3.5" />
                  <span>KuantoKusta</span>
                </a>
              </div>
            </div>

            <div className="border-t border-slate-800 p-4">
              <button
                type="button"
                onClick={() => saveProductToPreList(activeSheetProduct)}
                className="flex h-12 w-full items-center justify-center gap-2 rounded-xl bg-emerald-600 text-sm font-bold text-white active:scale-[0.98] transition-transform hover:bg-emerald-500"
              >
                <Plus className="h-4 w-4" />
                <span>Guardar nos Pré-Anúncios (0€ Empatado)</span>
              </button>
            </div>
          </div>
        </div>
      )}

      {/* ==================== FIXED ANDROID BOTTOM NAV BAR (MOBILE) ==================== */}
      <nav
        aria-label="Navegação principal"
        className="fixed bottom-0 inset-x-0 z-40 border-t border-slate-800/90 bg-[#0E1420]/95 backdrop-blur-md md:hidden"
      >
        <div className="grid h-16 grid-cols-3 items-center px-2">
          {(
            [
              { id: 'discover', label: 'Negócios', icon: Flame },
              { id: 'scanner', label: 'Validar', icon: ScanSearch },
              { id: 'prelist', label: 'Anúncios', icon: BookmarkCheck, badge: preListItems.length },
            ] as Array<{
              id: ActiveTab;
              label: string;
              icon: typeof Flame;
              badge?: number;
            }>
          ).map((tab) => {
            const Icon = tab.icon;
            const isActive = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => setActiveTab(tab.id)}
                className="flex min-h-[56px] flex-col items-center justify-center gap-0.5 text-center"
              >
                <div
                  className={`relative flex h-7 w-12 items-center justify-center rounded-full transition-colors ${
                    isActive ? 'bg-emerald-500/20 text-emerald-400' : 'text-slate-400'
                  }`}
                >
                  <Icon className="h-5 w-5" />
                  {tab.badge !== undefined && tab.badge > 0 && (
                    <span className="absolute -right-0.5 -top-1 flex h-4 min-w-[16px] items-center justify-center rounded-full bg-emerald-500 px-1 font-mono text-[9px] font-bold text-slate-950">
                      {tab.badge}
                    </span>
                  )}
                </div>
                <span
                  className={`text-[10px] font-semibold tracking-tight ${
                    isActive ? 'text-emerald-400' : 'text-slate-400'
                  }`}
                >
                  {tab.label}
                </span>
              </button>
            );
          })}
        </div>
      </nav>
    </div>
  );
}
