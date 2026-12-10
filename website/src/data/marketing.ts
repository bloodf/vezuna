import type { Locale } from '../lib/i18n';

// Product facts on this page match README.md, PRIVACY.md, docs/STORE_REVIEW_DRAFT.md,
// and the app's string catalogs:
// - Completely free: no paid price, no ads, no subscriptions, no paywalls.
// - Android 8.0+ / iOS 18.5+: README.md requirements.
// - Passphrase backups (12+ characters, no recovery, up to 24 MB): strings.xml backup_*.
// - App lock (biometrics or passcode, 5 minutes, Android FLAG_SECURE, iOS inactive-scene cover).
// - Health Connect & Apple Health: read-only multi-metric sync (steps, heart rate, weight,
//   blood pressure, SpO2, sleep, resting HR, blood glucose, temperature, respiratory rate,
//   active calories, distance, height, body fat).
// - Optional AI: 5 SHA-256-verified on-device GGUF models (Qwen 2.5 0.5B/1.5B, Gemma 3 1B/4B,
//   Gemma 4 E2B via Llamatik 2.6.0) with device RAM recommendation + opt-in BYOK Cloud AI
//   (Anthropic, OpenAI, Custom OpenAI-compatible). Never required for records, reminders, or exports.

export interface Screenshot { src: string; alt: string; caption: string; label?: string }

export interface BentoTile {
  category: 'records' | 'care' | 'trends' | 'activity';
  tag: string;
  title: string;
  body: string;
  bullets: string[];
}

export interface MarketingCopy {
  meta: { title: string; description: string };
  nav: { how: string; records: string; screens: string; ai: string; privacy: string; price: string; faq: string; docs: string; menu: string; home: string; product: string; openSource: string; howItWorks: string; localData: string };
  hero: {
    title: string; body: string; primary: string; secondary: string;
    facts: { term: string; value: string }[];
    screen: Screenshot;
    darkScreen: Screenshot;
  };
  bento: {
    title: string;
    body: string;
    tiles: BentoTile[];
  };
  gallery: {
    title: string;
    body: string;
    cta: string;
    screens: Screenshot[];
  };
  how: { title: string; body: string; steps: { title: string; body: string }[]; screen: Screenshot };
  ai: {
    title: string;
    body: string;
    localTitle: string;
    localBody: string;
    localPoints: string[];
    cloudTitle: string;
    cloudBody: string;
    cloudPoints: string[];
    guarantee: string;
    screen: Screenshot;
  };
  records: { title: string; body: string; items: { term: string; body: string }[]; screen: Screenshot };
  privacy: {
    title: string; body: string;
    columns: { what: string; where: string; leaves: string };
    rows: { what: string; where: string; leaves: string }[];
    note: string; policy: string; details: string;
  };
  price: { amount: string; title: string; body: string; status: string; primary: string; secondary: string };
  faq: { title: string; items: { question: string; answer: string }[] };
  footer: { tagline: string; docs: string; support: string; privacy: string; source: string; notices: string; medical: string; licenses: string; openSource: string; screens: string; howItWorks: string; localData: string };
  openSource: { title: string; body: string; points: string[]; terms: { term: string; body: string }[]; cta: string; secondary: string };
  explore: { title: string; body: string; more: string; cards: { key: string; title: string; body: string }[] };
}

const enShots = {
  today: '/assets/screen-en-today',
  records: '/assets/screen-en-records',
  care: '/assets/screen-en-care',
  trends: '/assets/screen-en-trends',
  ai: '/assets/screen-en-ai',
  more: '/assets/screen-en-more',
  dark: '/assets/screen-en-dark',
};

const ptShots = {
  today: '/assets/screen-pt-today',
  records: '/assets/screen-pt-records',
  care: '/assets/screen-pt-care',
  trends: '/assets/screen-pt-trends',
  ai: '/assets/screen-pt-ai',
  more: '/assets/screen-pt-more',
  dark: '/assets/screen-pt-dark',
};

export const marketingCopy: Record<Locale, MarketingCopy> = {
  en: {
    meta: {
      title: 'Vezuna: health records for your household, kept on your phone',
      description: 'Lab results, medication reminders, Health Connect & Apple Health vitals, and optional local or BYOK AI for your household — encrypted on your phone with no account or Vezuna server.',
    },
    nav: { how: 'How it works', records: 'Features', screens: 'Screens', ai: 'Optional AI', privacy: 'Privacy', price: 'Free', faq: 'Questions', docs: 'Docs', menu: 'Menu', home: 'Vezuna home', product: 'Product', openSource: 'Open source', howItWorks: 'How it works', localData: 'Local data' },
    hero: {
      title: 'Keep your household’s health records on your phone.',
      body: 'Import lab reports, verify every value before saving, track medications and vitals, and optionally run local or BYOK AI — encrypted on your device with no account and no Vezuna server.',
      primary: 'Read the getting-started guide', secondary: 'Explore all screens',
      facts: [
        { term: 'Price', value: 'Free · No ads' },
        { term: 'Phones', value: 'Android 8.0+ and iOS 18.5+' },
        { term: 'Languages', value: 'English, Português, Español' },
      ],
      screen: { src: enShots.today, label: 'Today', alt: 'Vezuna Today screen for fictional profile Ana Silva showing the Vitamin D next-dose card with Mark as taken, Skip and Snooze buttons, upcoming reminders, pending review banner, and the floating frosted glass dock.', caption: 'Today screen · Light theme · Synthetic household Ana Silva.' },
      darkScreen: { src: enShots.dark, label: 'Dark mode', alt: 'Vezuna Today screen in Deep Pine dark mode for fictional profile Ana Silva showing the coral Vitamin D card, reminders, review banner, and dark frosted glass dock.', caption: 'Today screen · Dark theme.' },
    },
    bento: {
      title: 'Designed for real household care, in Living Color.',
      body: 'Every area of Vezuna has its own color, clear hierarchy, and separate vault per person — so lab reports, medications, vitals, and backups never mix.',
      tiles: [
        {
          category: 'records',
          tag: 'Records & OCR',
          title: 'Lab reports & document vault',
          body: 'Photograph or import PDFs and images offline. Every extracted test, value, unit, and reference range stays a draft until you confirm it.',
          bullets: ['Offline OCR & PDF text extraction', 'Allergies, conditions, vaccinations & visits', 'Searchable confirmed history per person'],
        },
        {
          category: 'care',
          tag: 'Daily Care',
          title: 'Medication schedules & private reminders',
          body: 'Per-profile routines with local notifications, Taken / Skip / Snooze actions, 30-day adherence, and optional hidden medication names on the lock screen.',
          bullets: ['Local alarms with no push server', 'Supply tracking & dose history', 'Privacy-redacted lock-screen alerts'],
        },
        {
          category: 'trends',
          tag: 'Trends & Optional AI',
          title: 'Unit-safe trends & private AI on your terms',
          body: 'Compare confirmed lab values only when units match. Optionally add on-device GGUF models or your own Anthropic, OpenAI, or custom API key.',
          bullets: ['5 SHA-256-verified local GGUF models', 'Auto-recommended model for your device RAM', 'Opt-in BYOK Cloud AI with per-task routing'],
        },
        {
          category: 'activity',
          tag: 'Health Sync & Portability',
          title: 'Full device vitals, doctor exports & backups',
          body: 'Read-only import from Google Health Connect and Apple Health across 14+ health metrics, plus PDF/CSV appointment exports and passphrase-encrypted backups.',
          bullets: ['Steps, heart rate, blood pressure, SpO2, sleep & more', 'Doctor-ready PDF tables, charts & CSV', 'Portable 12+ char encrypted backups (up to 24 MB)'],
        },
      ],
    },
    gallery: {
      title: 'Full captures from the real app.',
      body: 'Unmodified full-height screens from the Android Compose app using the fictional Ana Silva household — including the floating frosted glass dock, Living Color cards, and Dark mode.',
      cta: 'See screenshot provenance',
      screens: [
        { src: enShots.today, label: 'Today', alt: 'Vezuna Today screen for Ana Silva with coral Vitamin D dose card, upcoming reminders, review banner, and frosted glass bottom dock.', caption: 'Today: next dose, upcoming reminders, and drafts waiting for review.' },
        { src: enShots.records, label: 'Records', alt: 'Vezuna Records screen for Ana Silva showing 3 values to review, 4 vault documents, allergies, conditions, vaccinations, visits, and search filters.', caption: 'Records: review queue, document vault, and structured health history.' },
        { src: enShots.care, label: 'Care', alt: 'Vezuna Care screen showing today’s Vitamin D schedule, Mark as taken button, alarm status, active medications, and dose history.', caption: 'Care: daily medication schedule, local reminders, and adherence.' },
        { src: enShots.trends, label: 'Trends', alt: 'Vezuna Trends screen showing Labs and Device switcher, date range chips, and Hemoglobin, Hepatitis B, and LDL cholesterol trend cards.', caption: 'Trends: unit-safe lab comparisons alongside device health metrics.' },
        { src: enShots.ai, label: 'AI & Models', alt: 'Vezuna AI models screen highlighting Gemma 4 E2B Flagship with Best for this device badge, 16 GB RAM recommendation, Gemma 3 1B Fast, and Gemma 3 4B Pro.', caption: 'Optional AI: device-matched on-device GGUF catalog and opt-in BYOK Cloud AI.' },
        { src: enShots.dark, label: 'Dark mode', alt: 'Vezuna Today screen in Deep Pine dark mode with glowing mint frosted glass dock indicator and high-contrast coral dose card.', caption: 'Dark theme: Deep Pine surfaces and frosted dark glass dock.' },
      ],
    },
    how: {
      title: 'A lab report becomes a record only after you check it.',
      body: 'Text recognition makes mistakes. Vezuna treats everything it reads as a draft and waits for your confirmation.',
      steps: [
        { title: 'Photograph or import the report', body: 'Use the camera, a saved image, or a PDF. Embedded text and OCR run locally on your phone.' },
        { title: 'Check the draft against the paper', body: 'Vezuna shows the test, value, unit, reference range, and date it read. Edit anything that differs from the original.' },
        { title: 'Confirm, compare, and share', body: 'Confirmed values join the person’s history, graph only when units match, and export cleanly to PDF or CSV.' },
      ],
      screen: { src: enShots.records, label: 'Records', alt: 'Vezuna Records screen for Ana Silva with 3 values to review banner, Documents vault, Health history categories, and search filters.', caption: 'Records: drafts waiting for review sit above confirmed history and vault documents.' },
    },
    ai: {
      title: 'Optional AI, always on your terms.',
      body: 'Use verified open-weight models completely offline on your phone, or connect your own cloud API key. Core records, reminders, trends, exports, and backups never depend on AI.',
      localTitle: 'On-device GGUF catalog',
      localBody: 'Five SHA-256-verified models run privately via Llamatik 2.6.0 with automatic best-model selection for your phone’s RAM and inline download progress.',
      localPoints: [
        'Qwen 2.5 0.5B Lite & 1.5B Balanced (Apache-2.0)',
        'Gemma 3 1B Fast & 4B Pro (Gemma)',
        'Gemma 4 E2B Flagship (Apache-2.0)',
        'RAM admission checks before every model load',
      ],
      cloudTitle: 'Opt-in BYOK Cloud AI',
      cloudBody: 'Bring your own API key for Anthropic, OpenAI, or any HTTPS OpenAI-compatible server. Keys stay encrypted in Android Keystore or iOS Keychain.',
      cloudPoints: [
        'Live /v1/models discovery after entering your key',
        'Per-task routing: Quick Q&A, Lab analysis, Summaries',
        'Direct device-to-provider HTTPS with zero Vezuna proxy',
        'Explicit consent and per-prompt record selection',
      ],
      guarantee: 'Off by default. Exporting a PDF, backing up your household, and tracking doses never require an AI model or internet connection.',
      screen: { src: enShots.ai, label: 'AI & Models', alt: 'Vezuna AI models screen showing Gemma 4 E2B Flagship recommended for the device, alongside Gemma 3 1B Fast and Gemma 3 4B Pro.', caption: 'AI & Models: best model suggested for your device RAM, with inline download progress.' },
    },
    records: {
      title: 'What Vezuna keeps for each person.',
      body: 'Every person in your household gets a separate profile. Records never mix between profiles.',
      items: [
        { term: 'Lab results & documents', body: 'Confirmed values with printed reference ranges, unit-safe trends, original report files, allergies, conditions, vaccinations, and visits.' },
        { term: 'Medications', body: 'Per-profile schedules, local reminders, Taken / Skip / Snooze actions, supply tracking, and 30-day adherence.' },
        { term: 'Google Health Connect & Apple Health', body: 'Optional read-only sync for steps, heart rate, weight, blood pressure, SpO2, sleep, resting heart rate, blood glucose, temperature, respiratory rate, active calories, distance, height, and body fat.' },
        { term: 'Emergency card & exports', body: 'One-tap summary of allergies, conditions, and medications, plus doctor-ready PDF and CSV exports sent via your phone’s share sheet.' },
        { term: 'Encrypted backups', body: 'A portable file protected by a 12+ character passphrase you choose, for one profile or the whole household with original files (up to 24 MB). Restore it on a new phone.' },
        { term: 'App lock', body: 'Biometrics or device passcode when Vezuna opens and after 5 minutes in the background. On Android, app lock blocks screenshots. On iOS, it covers inactive scenes.' },
      ],
      screen: { src: enShots.more, label: 'More', alt: 'Vezuna More screen showing Mint panel (Emergency card, Profiles, Exports, Backups), Coral Privacy and app lock, Citron Connected devices, Lavender AI & models, and frosted glass dock.', caption: 'More: Living Color hub for profiles, exports, backups, privacy, device sync, and AI.' },
    },
    privacy: {
      title: 'Where your records stay, and when they leave.',
      body: 'Vezuna has no account and no Vezuna server. Your phone is the only place your records exist until you explicitly export, back up, or opt into BYOK Cloud AI.',
      columns: { what: 'Data', where: 'Where it stays', leaves: 'When it leaves the phone' },
      rows: [
        { what: 'Health records', where: 'An encrypted vault on the phone, separated by profile', leaves: 'Only when you export, back up, or explicitly share a prompt with BYOK Cloud AI' },
        { what: 'PDF and CSV exports', where: 'A plain file you create on request', leaves: 'When you share or save it. From then on it is outside the vault' },
        { what: 'Backups', where: 'A file encrypted with your 12+ character passphrase', leaves: 'Wherever you save it. Without the passphrase nobody can open it, including us' },
        { what: 'Health Connect & Apple Health', where: 'Read-only on device with your permission, never written back', leaves: 'Never sent to any server' },
        { what: 'Optional AI (Local or BYOK)', where: 'Local GGUF runs offline; BYOK keys stay encrypted in Keystore / Keychain', leaves: 'Local models never leave the phone; opt-in BYOK sends only selected prompt text directly to your chosen provider over HTTPS' },
        { what: 'App stores', where: 'Free distribution via the App Store or Google Play', leaves: 'No purchase or ads; the store never sees your records' },
      ],
      note: 'Android encrypts the vault with AES-256-GCM using Android Keystore. iPhone uses CryptoKit AES-GCM. The Android INTERNET permission is used strictly for opt-in model downloads and opt-in BYOK Cloud AI calls — zero analytics, ads, or publisher servers. No independent security audit has been done yet.',
      policy: 'Privacy policy', details: 'Technical privacy details',
    },
    price: {
      amount: 'Free',
      title: 'Completely free. No ads, no subscriptions, no paywalls.',
      body: 'Vezuna is 100% free on the App Store and Google Play — no paid tiers, no in-app purchases, no ads, and no tracking. Every feature is included from day one.',
      status: 'Not available to download yet. No stable release has been published.',
      primary: 'Read the getting-started guide', secondary: 'Follow the source on GitHub',
    },
    faq: {
      title: 'Questions',
      items: [
        { question: 'When can I download it?', answer: 'After App Store and Google Play review. Both listings are in preparation, and there are no store download links until review is complete. You can build the MIT-licensed source yourself today.' },
        { question: 'Which phones does it run on?', answer: 'Android 8.0 or later, and iPhone with iOS 18.5 or later. There is no Mac or desktop version.' },
        { question: 'Does Vezuna give medical advice?', answer: 'No. It organizes personal health records. It does not diagnose, recommend treatment, or change doses. Always check imported values against the original report and talk to a qualified healthcare professional.' },
        { question: 'What happens if I lose my phone?', answer: 'Your records exist only on that phone. If you made a backup and remember its passphrase, restore it on the new phone. Without a backup, the records cannot be recovered.' },
        { question: 'How does optional AI work?', answer: 'AI is completely optional. You can download a SHA-256-verified on-device GGUF model (Qwen 2.5, Gemma 3, or Gemma 4 E2B — with the best fit recommended for your phone’s RAM) to run 100% offline, or opt into BYOK Cloud AI with your own Anthropic, OpenAI, or custom HTTPS endpoint key. Records, reminders, trends, exports, and backups never depend on AI.' },
        { question: 'Which health metrics can it import from my phone?', answer: 'With your read-only permission, Vezuna imports steps, heart rate, weight, blood pressure, blood oxygen (SpO2), sleep duration, resting heart rate, blood glucose, body temperature, respiratory rate, active calories, distance, height, and body fat from Google Health Connect and Apple Health. You can allow any subset.' },
        { question: 'Which languages are included?', answer: 'English, Brazilian Portuguese, and Spanish. The app follows your phone’s language.' },
      ],
    },
    footer: {
      tagline: 'Your health, in one place.', docs: 'Documentation', support: 'Support', privacy: 'Privacy policy', source: 'Source code', notices: 'Third-party notices',
      medical: 'Vezuna organizes personal health records. It does not replace advice from a qualified healthcare professional.',
      licenses: 'Source and original artwork under MIT. Plus Jakarta Sans and Noto Sans under SIL OFL 1.1.',
      openSource: 'Open source', screens: 'Screens', howItWorks: 'How it works', localData: 'Local data',
    },
    openSource: {
      title: 'The app source is MIT licensed.',
      body: 'Vezuna is built in public. The app source is under the MIT license, so you can read it, build it on your machine, and change it. Third-party fonts, SDKs, model weights, and native libraries keep their own terms, listed transparently in our notices.',
      points: [
        'MIT for shared, composeApp, iosApp, tools, scripts, docs, and this website.',
        'Separate terms for Plus Jakarta Sans, Noto Sans, ML Kit, Play Core, model weights, and Llamatik native libraries.',
        'Contributions welcome: one change per pull request, three string catalogs, synthetic data only.',
      ],
      terms: [
        { term: 'App source', body: 'MIT, in the LICENSE file at the repository root.' },
        { term: 'Original artwork', body: 'MIT under brand/LICENSE, without trademark rights.' },
        { term: 'Fonts', body: 'Plus Jakarta Sans and Noto Sans under SIL OFL 1.1, not relicensed by MIT.' },
        { term: 'Model weights', body: 'Never committed to git. Downloaded opt-in with SHA-256 verification under each model’s license (Apache-2.0 or Gemma).' },
        { term: 'Native libraries', body: 'Llamatik 2.6.0 attribution remains a tracked release gate.' },
      ],
      cta: 'Read the open source page', secondary: 'Browse the repository',
    },
    explore: {
      title: 'More from this site',
      body: 'Four pages that go deeper than the summary above.',
      more: 'Read more',
      cards: [
        { key: 'screens', title: 'Screens', body: 'Full captures of the real app in English and Portuguese, and what they prove.' },
        { key: 'howItWorks', title: 'How it works', body: 'From a paper report to a confirmed value, reminders, device vitals, exports, and backups.' },
        { key: 'localData', title: 'Local data', body: 'Where each record is stored, which keys protect it, and how to remove it.' },
        { key: 'openSource', title: 'Open source', body: 'The MIT license, what it covers, what it does not, and how to build the app yourself.' },
      ],
    },
  },
  'pt-br': {
    meta: {
      title: 'Vezuna: registros de saúde da família, guardados no seu celular',
      description: 'Exames, lembretes de medicamentos, dados do Google Health Connect e Apple Saúde, e IA opcional local ou BYOK para a família — criptografados no seu celular, sem conta e sem servidor.',
    },
    nav: { how: 'Como funciona', records: 'Recursos', screens: 'Telas', ai: 'IA opcional', privacy: 'Privacidade', price: 'Grátis', faq: 'Perguntas', docs: 'Docs', menu: 'Menu', home: 'Início do Vezuna', product: 'Produto', openSource: 'Código aberto', howItWorks: 'Como funciona', localData: 'Dados locais' },
    hero: {
      title: 'Guarde os registros de saúde da família no seu celular.',
      body: 'Importe exames, confira cada valor antes de salvar, acompanhe medicamentos e sinais vitais e use IA local ou BYOK quando quiser — tudo criptografado no aparelho, sem conta e sem servidor do Vezuna.',
      primary: 'Ler o guia de primeiros passos', secondary: 'Ver todas as telas',
      facts: [
        { term: 'Preço', value: 'Grátis · Sem anúncios' },
        { term: 'Celulares', value: 'Android 8.0+ e iOS 18.5+' },
        { term: 'Idiomas', value: 'English, Português, Español' },
      ],
      screen: { src: ptShots.today, label: 'Hoje', alt: 'Tela Hoje do Vezuna em português para o perfil fictício Ana Silva: cartão coral de próxima dose de Vitamin D com Marcar como tomada, Pular e Adiar 10 min, próximos lembretes, aviso de 3 valores para revisar e barra flutuante de vidro fosco.', caption: 'Tela Hoje · Tema claro · Família fictícia Ana Silva.' },
      darkScreen: { src: ptShots.dark, label: 'Modo escuro', alt: 'Tela Hoje do Vezuna em modo escuro Deep Pine para o perfil fictício Ana Silva, com cartão coral de Vitamin D, lembretes e barra flutuante de vidro fosco escuro.', caption: 'Tela Hoje · Tema escuro.' },
    },
    bento: {
      title: 'Feito para cuidar da família, com Living Color.',
      body: 'Cada área do Vezuna tem sua própria cor, hierarquia clara e um cofre separado por pessoa — exames, remédios, sinais vitais e backups nunca se misturam.',
      tiles: [
        {
          category: 'records',
          tag: 'Registros e OCR',
          title: 'Laudos de exames e cofre de documentos',
          body: 'Fotografe ou importe PDFs e imagens offline. Cada exame, valor, unidade e referência fica como rascunho até você conferir e confirmar.',
          bullets: ['OCR offline e leitura direta de PDF', 'Alergias, condições, vacinas e consultas', 'Histórico confirmado e pesquisável por pessoa'],
        },
        {
          category: 'care',
          tag: 'Cuidados diários',
          title: 'Rotina de medicamentos e lembretes privados',
          body: 'Horários por perfil com notificações locais, ações Tomada / Pular / Adiar, adesão em 30 dias e opção de ocultar o nome do remédio na tela bloqueada.',
          bullets: ['Alarmes locais sem servidor de push', 'Controle de estoque e histórico de doses', 'Notificações com privacidade na tela de bloqueio'],
        },
        {
          category: 'trends',
          tag: 'Tendências e IA opcional',
          title: 'Gráficos com unidades seguras e IA do seu jeito',
          body: 'Compare resultados confirmados apenas com unidades compatíveis. Opcionalmente use modelos GGUF locais ou sua própria chave da Anthropic, OpenAI ou endpoint customizado.',
          bullets: ['5 modelos GGUF locais verificados com SHA-256', 'Sugestão automática do melhor modelo para sua RAM', 'IA na nuvem BYOK opcional com roteamento por tarefa'],
        },
        {
          category: 'activity',
          tag: 'Saúde conectada e backups',
          title: 'Dados completos do aparelho, PDF para consulta e backup',
          body: 'Importação só leitura do Google Health Connect e Apple Saúde em mais de 14 métricas, exportação em PDF/CSV e backups criptografados com frase-senha.',
          bullets: ['Passos, batimentos, pressão, SpO2, sono, glicemia e mais', 'PDF pronto para consulta com tabelas e gráficos', 'Backup portátil com frase de 12+ caracteres (até 24 MB)'],
        },
      ],
    },
    gallery: {
      title: 'Capturas completas do app real em português.',
      body: 'Telas inteiras sem cortes do app Android em Compose com a família fictícia Ana Silva — mostrando a barra flutuante de vidro fosco, cartões Living Color e modo escuro.',
      cta: 'Ver detalhes das capturas',
      screens: [
        { src: ptShots.today, label: 'Hoje', alt: 'Tela Hoje do Vezuna em português para Ana Silva com cartão coral de Vitamin D, próximos lembretes, aviso de 3 valores para revisar e barra flutuante de vidro fosco.', caption: 'Hoje: próxima dose, próximos lembretes e rascunhos aguardando revisão.' },
        { src: ptShots.records, label: 'Registros', alt: 'Tela Registros do Vezuna em português para Ana Silva com 3 valores para revisar, cofre de documentos, alergias, condições, vacinas, consultas e busca.', caption: 'Registros: fila de revisão, cofre de documentos e histórico clínico.' },
        { src: ptShots.care, label: 'Cuidados', alt: 'Tela Cuidados do Vezuna em português mostrando a agenda de hoje de Vitamin D, botão Marcar como tomada, medicamentos ativos e histórico de doses.', caption: 'Cuidados: agenda diária de medicamentos, lembretes locais e adesão.' },
        { src: ptShots.trends, label: 'Tendências', alt: 'Tela Tendências do Vezuna em português com seletor Exames e Aparelho, filtros de período e cartões de Hemoglobina, Hepatite B e LDL.', caption: 'Tendências: evolução de exames com unidades compatíveis e sinais vitais.' },
        { src: ptShots.ai, label: 'IA e modelos', alt: 'Tela de modelos de IA do Vezuna em português destacando Gemma 4 E2B Flagship com selo Melhor para este aparelho, recomendação de RAM, Gemma 3 1B Fast e Gemma 3 4B Pro.', caption: 'IA opcional: catálogo GGUF recomendado para o aparelho e APIs BYOK.' },
        { src: ptShots.dark, label: 'Modo escuro', alt: 'Tela Hoje do Vezuna em português no modo escuro Deep Pine com barra flutuante de vidro fosco escuro e indicador menta.', caption: 'Tema escuro: superfícies Deep Pine e barra flutuante em vidro fosco.' },
      ],
    },
    how: {
      title: 'Um exame só vira registro depois que você confere.',
      body: 'O reconhecimento de texto erra. Por isso o Vezuna trata tudo o que lê como rascunho e espera sua confirmação.',
      steps: [
        { title: 'Fotografe ou importe o laudo', body: 'Use a câmera, uma imagem salva ou um PDF. O texto embutido e o OCR rodam localmente no celular.' },
        { title: 'Confira o rascunho com o papel', body: 'O Vezuna mostra exame, valor, unidade, intervalo de referência e data. Corrija qualquer diferença em relação ao original.' },
        { title: 'Confirme, compare e leve à consulta', body: 'Valores confirmados entram no histórico da pessoa, só entram no mesmo gráfico com unidades compatíveis e saem em PDF ou CSV.' },
      ],
      screen: { src: ptShots.records, label: 'Registros', alt: 'Tela Registros do Vezuna em português para Ana Silva com aviso de 3 valores para revisar, Documentos, Histórico de saúde e busca.', caption: 'Registros: rascunhos para revisão ficam acima do histórico confirmado e dos documentos.' },
    },
    ai: {
      title: 'IA opcional, sempre sob o seu controle.',
      body: 'Rode modelos abertos verificados 100% offline no celular ou conecte sua própria chave de API. Registros, lembretes, tendências, exportações e backups nunca dependem de IA.',
      localTitle: 'Catálogo GGUF no aparelho',
      localBody: 'Cinco modelos verificados com SHA-256 rodam localmente com Llamatik 2.6.0, recomendação automática para a RAM do seu celular e barra de progresso inline.',
      localPoints: [
        'Qwen 2.5 0.5B Lite e 1.5B Balanced (Apache-2.0)',
        'Gemma 3 1B Fast e 4B Pro (Gemma)',
        'Gemma 4 E2B Flagship (Apache-2.0)',
        'Checagem de RAM e armazenamento antes de carregar',
      ],
      cloudTitle: 'IA na nuvem BYOK (opcional)',
      cloudBody: 'Use sua própria chave da Anthropic, OpenAI ou servidor compatível via HTTPS. As chaves ficam criptografadas no Android Keystore ou iOS Keychain.',
      cloudPoints: [
        'Descoberta automática via /v1/models após inserir a chave',
        'Modelo por tarefa: Perguntas rápidas, Análise de exames, Resumos',
        'HTTPS direto do aparelho ao provedor, sem servidor do Vezuna',
        'Consentimento explícito e seleção do que enviar',
      ],
      guarantee: 'Desativada por padrão. Exportar PDF, fazer backup da família e controlar doses nunca exigem modelo de IA nem internet.',
      screen: { src: ptShots.ai, label: 'IA e modelos', alt: 'Tela de modelos de IA do Vezuna em português mostrando Gemma 4 E2B Flagship recomendado para o aparelho, Gemma 3 1B Fast e Gemma 3 4B Pro.', caption: 'IA e modelos: sugestão automática para a RAM do aparelho e download com barra de progresso.' },
    },
    records: {
      title: 'O que o Vezuna guarda para cada pessoa.',
      body: 'Cada pessoa da família tem um perfil separado. Os registros nunca se misturam entre perfis.',
      items: [
        { term: 'Exames e documentos', body: 'Valores confirmados com intervalo de referência original, tendências por unidade, arquivos dos laudos, alergias, condições, vacinas e consultas.' },
        { term: 'Medicamentos', body: 'Horários por perfil, lembretes locais, ações Tomada / Pular / Adiar, controle de estoque e adesão em 30 dias.' },
        { term: 'Google Health Connect e Apple Saúde', body: 'Importação só leitura opcional de passos, batimentos, peso, pressão arterial, SpO2, sono, FC em repouso, glicemia, temperatura, respiração, calorias ativas, distância, altura e gordura corporal.' },
        { term: 'Cartão de emergência e exportações', body: 'Resumo rápido de alergias, condições e remédios, além de PDF e CSV prontos para consulta pelo compartilhamento do celular.' },
        { term: 'Backups criptografados', body: 'Arquivo portátil protegido por uma frase-senha de 12+ caracteres que você escolhe, de um perfil ou da família toda com anexos (até 24 MB). Restaure num celular novo.' },
        { term: 'Bloqueio do app', body: 'Biometria ou senha do aparelho ao abrir e após 5 minutos em segundo plano. No Android bloqueia capturas de tela; no iOS cobre cenas inativas.' },
      ],
      screen: { src: ptShots.more, label: 'Mais', alt: 'Tela Mais do Vezuna em português mostrando painel menta (Cartão de emergência, Perfis, Exportações, Backups), coral Privacidade e bloqueio, citron Dispositivos, lavanda Assistente de IA e barra flutuante de vidro fosco.', caption: 'Mais: central Living Color para perfis, exportações, backups, privacidade, saúde conectada e IA.' },
    },
    privacy: {
      title: 'Onde seus registros ficam, e quando saem.',
      body: 'O Vezuna não tem conta nem servidor próprio. O celular é o único lugar onde seus registros existem até você exportar, fazer backup ou ativar uma chave BYOK.',
      columns: { what: 'Dado', where: 'Onde fica', leaves: 'Quando sai do celular' },
      rows: [
        { what: 'Registros de saúde', where: 'Num cofre criptografado no celular, separado por perfil', leaves: 'Só quando você exporta, faz backup ou envia explicitamente a uma API BYOK' },
        { what: 'Exportações em PDF e CSV', where: 'Um arquivo comum criado quando você pede', leaves: 'Quando você compartilha ou salva. A partir daí fica fora do cofre' },
        { what: 'Backups', where: 'Um arquivo criptografado com sua frase-senha de 12+ caracteres', leaves: 'Onde você salvar. Sem a frase-senha ninguém abre, nem a gente' },
        { what: 'Health Connect e Apple Saúde', where: 'Lidos localmente com sua permissão, nunca regravados', leaves: 'Nunca são enviados para servidores' },
        { what: 'IA opcional (Local ou BYOK)', where: 'Modelos GGUF rodam offline; chaves BYOK ficam no Keystore / Keychain', leaves: 'Modelos locais nunca saem do celular; BYOK envia só o prompt escolhido direto ao seu provedor via HTTPS' },
        { what: 'Lojas de aplicativos', where: 'Distribuição gratuita na App Store e no Google Play', leaves: 'Sem compra nem anúncios; a loja nunca vê seus registros' },
      ],
      note: 'No Android, o cofre usa AES-256-GCM com chave no Android Keystore. No iPhone, CryptoKit AES-GCM. A permissão INTERNET no Android existe estritamente para downloads opcionais de modelos e chamadas opcionais de API BYOK — zero analítica, anúncios ou servidor próprio. Ainda não houve auditoria de segurança independente.',
      policy: 'Política de privacidade', details: 'Detalhes técnicos de privacidade (em inglês)',
    },
    price: {
      amount: 'Grátis',
      title: 'Totalmente gratuito. Sem anúncios, sem assinatura, sem recursos pagos.',
      body: 'O Vezuna é 100% gratuito na App Store e no Google Play — sem planos pagos, sem compras no app, sem anúncios e sem rastreamento. Todos os recursos estão incluídos desde o início.',
      status: 'Ainda não dá para baixar. Nenhuma versão estável foi publicada.',
      primary: 'Ler o guia de primeiros passos', secondary: 'Acompanhar o código no GitHub',
    },
    faq: {
      title: 'Perguntas',
      items: [
        { question: 'Quando vou poder baixar?', answer: 'Depois da análise da App Store e do Google Play. As duas páginas estão em preparação e não há links de loja até a aprovação. Você já pode compilar o código MIT hoje pelo GitHub.' },
        { question: 'Em quais celulares funciona?', answer: 'Android 8.0 ou posterior e iPhone com iOS 18.5 ou posterior. Não existe versão para Mac ou computador.' },
        { question: 'O Vezuna dá orientação médica?', answer: 'Não. Ele organiza registros pessoais de saúde. Não diagnostica, não recomenda tratamento e não muda doses. Confira sempre os valores importados com o laudo original e fale com um profissional de saúde.' },
        { question: 'E se eu perder o celular?', answer: 'Seus registros existem só naquele celular. Se você fez um backup e lembra a frase-senha, restaure no celular novo. Sem backup, os registros não podem ser recuperados.' },
        { question: 'Como funciona a IA opcional?', answer: 'A IA é totalmente opcional. Você pode baixar um modelo GGUF verificado com SHA-256 (Qwen 2.5, Gemma 3 ou Gemma 4 E2B — com recomendação automática para a RAM do seu celular) para rodar 100% offline, ou usar sua própria chave de API (Anthropic, OpenAI ou endpoint HTTPS customizado). Registros, lembretes, exportações e backups nunca dependem de IA.' },
        { question: 'Quais dados de saúde ele importa do celular?', answer: 'Com sua permissão só leitura, o Vezuna importa passos, batimentos cardíacos, peso, pressão arterial, oxigênio no sangue (SpO2), sono, FC em repouso, glicemia, temperatura corporal, frequência respiratória, calorias ativas, distância, altura e gordura corporal do Google Health Connect e do Apple Saúde. Você escolhe quais liberar.' },
        { question: 'Quais idiomas estão incluídos?', answer: 'Inglês, português do Brasil e espanhol. O app segue o idioma do celular.' },
      ],
    },
    footer: {
      tagline: 'Sua saúde, em um só lugar.', docs: 'Documentação', support: 'Suporte', privacy: 'Política de privacidade', source: 'Código-fonte', notices: 'Avisos de terceiros',
      medical: 'O Vezuna organiza registros pessoais de saúde. Ele não substitui a orientação de um profissional de saúde qualificado.',
      licenses: 'Código e arte original sob MIT. Plus Jakarta Sans e Noto Sans sob SIL OFL 1.1.',
      openSource: 'Código aberto', screens: 'Telas', howItWorks: 'Como funciona', localData: 'Dados locais',
    },
    openSource: {
      title: 'O código do app é MIT.',
      body: 'O Vezuna é construído em público. O código do app está sob a licença MIT, então você pode ler, compilar na sua máquina e alterar. Fontes, SDKs, pesos de modelos e bibliotecas nativas mantêm seus próprios termos, listados com transparência nos avisos.',
      points: [
        'MIT para shared, composeApp, iosApp, tools, scripts, docs e este site.',
        'Termos separados para Plus Jakarta Sans, Noto Sans, ML Kit, Play Core, modelos e bibliotecas nativas do Llamatik.',
        'Contribuições são bem-vindas: uma mudança por pull request, três catálogos de texto, só dados sintéticos.',
      ],
      terms: [
        { term: 'Código do app', body: 'MIT, no arquivo LICENSE da raiz do repositório.' },
        { term: 'Arte original', body: 'MIT em brand/LICENSE, sem direito de marca registrada.' },
        { term: 'Fontes', body: 'Plus Jakarta Sans e Noto Sans sob SIL OFL 1.1, não relicenciadas pelo MIT.' },
        { term: 'Pesos de modelos', body: 'Nunca no git. Baixados só se você optar, com verificação SHA-256 sob a licença de cada modelo (Apache-2.0 ou Gemma).' },
        { term: 'Bibliotecas nativas', body: 'A atribuição do Llamatik 2.6.0 continua sendo uma pendência de release.' },
      ],
      cta: 'Ler a página de código aberto', secondary: 'Ver o repositório',
    },
    explore: {
      title: 'Mais neste site',
      body: 'Quatro páginas que aprofundam cada detalhe do resumo acima.',
      more: 'Leia mais',
      cards: [
        { key: 'screens', title: 'Telas', body: 'Capturas completas do app real em inglês e português, e o que cada uma comprova.' },
        { key: 'howItWorks', title: 'Como funciona', body: 'Do laudo em papel ao valor confirmado, lembretes, sinais vitais, exportação e backup.' },
        { key: 'localData', title: 'Dados locais', body: 'Onde cada registro é guardado, quais chaves protegem e como remover.' },
        { key: 'openSource', title: 'Código aberto', body: 'A licença MIT, o que ela cobre, o que não cobre, e como compilar o app você mesmo.' },
      ],
    },
  },
  es: {
    meta: {
      title: 'Vezuna: registros de salud de tu familia, guardados en tu teléfono',
      description: 'Análisis, recordatorios de medicamentos, datos de Health Connect y Apple Salud, e IA opcional local o BYOK para tu familia — cifrados en tu teléfono, sin cuenta ni servidor.',
    },
    nav: { how: 'Cómo funciona', records: 'Funciones', screens: 'Pantallas', ai: 'IA opcional', privacy: 'Privacidad', price: 'Gratis', faq: 'Preguntas', docs: 'Docs', menu: 'Menú', home: 'Inicio de Vezuna', product: 'Producto', openSource: 'Código abierto', howItWorks: 'Cómo funciona', localData: 'Datos locales' },
    hero: {
      title: 'Guarda los registros de salud de tu familia en tu teléfono.',
      body: 'Importa análisis, revisa cada valor antes de guardarlo, controla medicamentos y signos vitales, y usa IA local o BYOK si lo deseas — cifrado en tu dispositivo, sin cuenta ni servidor de Vezuna.',
      primary: 'Leer la guía de inicio', secondary: 'Ver todas las pantallas',
      facts: [
        { term: 'Precio', value: 'Gratis · Sin anuncios' },
        { term: 'Teléfonos', value: 'Android 8.0+ y iOS 18.5+' },
        { term: 'Idiomas', value: 'English, Português, Español' },
      ],
      screen: { src: enShots.today, label: 'Today', alt: 'Pantalla Today de Vezuna para el perfil ficticio Ana Silva con tarjeta coral de Vitamin D, botones Mark as taken, Skip y Snooze, próximos recordatorios y barra flotante de vidrio esmerilado.', caption: 'Pantalla Today · Tema claro · Perfil ficticio Ana Silva.' },
      darkScreen: { src: enShots.dark, label: 'Modo oscuro', alt: 'Pantalla Today de Vezuna en modo oscuro Deep Pine con tarjeta coral de Vitamin D y barra flotante de vidrio esmerilado oscuro.', caption: 'Pantalla Today · Tema oscuro.' },
    },
    bento: {
      title: 'Pensada para el cuidado diario, en Living Color.',
      body: 'Cada área de Vezuna tiene su propio color, jerarquía clara y un almacén separado por persona — los análisis, medicamentos y copias nunca se mezclan.',
      tiles: [
        {
          category: 'records',
          tag: 'Registros y OCR',
          title: 'Informes de laboratorio y bóveda de documentos',
          body: 'Fotografía o importa PDFs e imágenes sin conexión. Cada valor y rango de referencia se queda como borrador hasta que lo confirmas.',
          bullets: ['OCR local y lectura directa de PDF', 'Alergias, condiciones, vacunas y citas', 'Historial confirmado y buscable por persona'],
        },
        {
          category: 'care',
          tag: 'Cuidado diario',
          title: 'Medicamentos y recordatorios privados',
          body: 'Horarios por perfil con notificaciones locales, acciones Tomada / Omitir / Posponer, adherencia de 30 días y opción de ocultar nombres en pantalla bloqueada.',
          bullets: ['Alarmas locales sin servidor push', 'Control de existencias e historial', 'Alertas discretas en pantalla de bloqueo'],
        },
        {
          category: 'trends',
          tag: 'Tendencias e IA opcional',
          title: 'Tendencias seguras e IA bajo tus reglas',
          body: 'Compara resultados confirmados solo con unidades compatibles. Opcionalmente añade modelos GGUF locales o tu propia clave de Anthropic, OpenAI o endpoint personalizado.',
          bullets: ['5 modelos GGUF locales verificados con SHA-256', 'Modelo recomendado automáticamente según tu RAM', 'IA en la nube BYOK opcional por tipo de tarea'],
        },
        {
          category: 'activity',
          tag: 'Salud conectada y copias',
          title: 'Signos vitales, exportación PDF y copias cifradas',
          body: 'Importación solo lectura desde Google Health Connect y Apple Salud en más de 14 métricas, exportación PDF/CSV y copias protegidas con frase de contraseña.',
          bullets: ['Pasos, pulso, presión, SpO2, sueño, glucosa y más', 'PDF con tablas y gráficos listo para la consulta', 'Copia portátil con frase de 12+ caracteres (hasta 24 MB)'],
        },
      ],
    },
    gallery: {
      title: 'Capturas completas de la app real.',
      body: 'Pantallas completas de la app Android en Compose con la familia ficticia Ana Silva — mostrando la barra flotante de vidrio esmerilado, tarjetas Living Color y modo oscuro.',
      cta: 'Ver detalles de capturas',
      screens: [
        { src: enShots.today, label: 'Today', alt: 'Pantalla Today de Vezuna para Ana Silva con tarjeta coral de Vitamin D, recordatorios y barra flotante de vidrio esmerilado.', caption: 'Today: próxima dosis, recordatorios y borradores por revisar.' },
        { src: enShots.records, label: 'Records', alt: 'Pantalla Records de Vezuna para Ana Silva con 3 valores por revisar, documentos, alergias, condiciones, vacunas y búsqueda.', caption: 'Records: cola de revisión, bóveda de documentos e historial.' },
        { src: enShots.care, label: 'Care', alt: 'Pantalla Care de Vezuna mostrando la agenda de Vitamin D, botón Mark as taken, estado de alarmas y medicamentos activos.', caption: 'Care: agenda diaria de medicamentos y adherencia.' },
        { src: enShots.trends, label: 'Trends', alt: 'Pantalla Trends de Vezuna con selector Labs y Device, filtros de período y tarjetas de Hemoglobina, Hepatitis B y LDL.', caption: 'Trends: comparaciones seguras por unidad y datos del dispositivo.' },
        { src: enShots.ai, label: 'AI & Models', alt: 'Pantalla de modelos de IA de Vezuna destacando Gemma 4 E2B Flagship recomendado para el dispositivo junto a Gemma 3 1B Fast y 4B Pro.', caption: 'IA opcional: catálogo GGUF recomendado para tu RAM y APIs BYOK.' },
        { src: enShots.dark, label: 'Modo oscuro', alt: 'Pantalla Today de Vezuna en modo oscuro Deep Pine con barra flotante esmerilada oscura.', caption: 'Tema oscuro: superficies Deep Pine y barra flotante esmerilada.' },
      ],
    },
    how: {
      title: 'Un análisis se vuelve registro solo cuando tú lo revisas.',
      body: 'El reconocimiento de texto se equivoca. Vezuna trata lo que lee como un borrador y te espera.',
      steps: [
        { title: 'Fotografía o importa el informe', body: 'Usa la cámara, una imagen guardada o un PDF. El texto y el OCR se ejecutan en el teléfono.' },
        { title: 'Compara el borrador con el papel', body: 'Vezuna muestra la prueba, el valor, la unidad, el rango de referencia y la fecha. Corrige cualquier diferencia.' },
        { title: 'Confirma, compara y comparte', body: 'Los resultados confirmados entran al historial, solo se grafican juntos con la misma unidad y se exportan en PDF o CSV.' },
      ],
      screen: { src: enShots.records, label: 'Records', alt: 'Pantalla Records de Vezuna para Ana Silva con aviso 3 values to review, documentos e historial.', caption: 'Registros: los borradores por revisar aparecen sobre el historial confirmado.' },
    },
    ai: {
      title: 'IA opcional, siempre bajo tu control.',
      body: 'Ejecuta modelos abiertos verificados sin conexión en tu teléfono o conecta tu propia clave API. Los registros, recordatorios, tendencias, exportaciones y copias nunca dependen de IA.',
      localTitle: 'Catálogo GGUF en el dispositivo',
      localBody: 'Cinco modelos verificados con SHA-256 se ejecutan localmente con Llamatik 2.6.0, recomendación según la RAM del teléfono y progreso de descarga integrado.',
      localPoints: [
        'Qwen 2.5 0.5B Lite y 1.5B Balanced (Apache-2.0)',
        'Gemma 3 1B Fast y 4B Pro (Gemma)',
        'Gemma 4 E2B Flagship (Apache-2.0)',
        'Comprobación de RAM y almacenamiento antes de cargar',
      ],
      cloudTitle: 'IA en la nube BYOK (opcional)',
      cloudBody: 'Usa tu propia clave de Anthropic, OpenAI o servidor HTTPS compatible. Las claves se cifran en Android Keystore o iOS Keychain.',
      cloudPoints: [
        'Descubrimiento en vivo vía /v1/models al introducir tu clave',
        'Ruteo por tarea: Preguntas rápidas, Análisis y Resúmenes',
        'HTTPS directo al proveedor, sin servidor intermedio de Vezuna',
        'Consentimiento explícito y selección de registros por consulta',
      ],
      guarantee: 'Desactivada por defecto. Exportar PDF, hacer copias de seguridad y gestionar dosis nunca requieren IA ni internet.',
      screen: { src: enShots.ai, label: 'AI & Models', alt: 'Pantalla de modelos de IA mostrando Gemma 4 E2B Flagship recomendado para el dispositivo.', caption: 'IA y modelos: recomendación automática según la RAM y progreso integrado.' },
    },
    records: {
      title: 'Lo que Vezuna guarda para cada persona.',
      body: 'Cada persona de la familia tiene un perfil separado. Los registros nunca se mezclan entre perfiles.',
      items: [
        { term: 'Análisis y documentos', body: 'Valores confirmados con su rango de referencia original, tendencias seguras, archivos PDF/imagen, alergias, condiciones, vacunas y citas.' },
        { term: 'Medicamentos', body: 'Horarios por perfil, recordatorios locales, acciones Tomada / Omitir / Posponer y adherencia de 30 días.' },
        { term: 'Google Health Connect y Apple Salud', body: 'Importación solo lectura opcional de pasos, frecuencia cardíaca, peso, presión arterial, SpO2, sueño, pulso en reposo, glucosa, temperatura, respiración, calorías activas, distancia, estatura y grasa corporal.' },
        { term: 'Tarjeta de emergencia y exportaciones', body: 'Resumen rápido de alergias, condiciones y medicamentos, más exportación PDF y CSV mediante el menú compartir.' },
        { term: 'Copias de seguridad cifradas', body: 'Archivo portátil cifrado con tu frase de 12+ caracteres, de un perfil o de toda la familia con archivos originales (hasta 24 MB). Restáuralo en un teléfono nuevo.' },
        { term: 'Bloqueo de la app', body: 'Biometría o código del dispositivo al abrir y tras 5 minutos en segundo plano. En Android impide capturas; en iOS cubre escenas inactivas.' },
      ],
      screen: { src: enShots.more, label: 'More', alt: 'Pantalla More de Vezuna con paneles Living Color para Emergency card, Profiles, Exports, Backups, Privacy, Connected devices y AI & models.', caption: 'Más: centro Living Color para perfiles, exportaciones, copias, privacidad, dispositivos e IA.' },
    },
    privacy: {
      title: 'Dónde se quedan tus registros, y cuándo salen.',
      body: 'Vezuna no tiene cuenta ni servidor propio. El teléfono es el único lugar donde existen tus registros hasta que exportes, hagas copia o actives BYOK.',
      columns: { what: 'Dato', where: 'Dónde se queda', leaves: 'Cuándo sale del teléfono' },
      rows: [
        { what: 'Registros de salud', where: 'En un almacén cifrado en el teléfono, separado por perfil', leaves: 'Solo cuando exportas, haces copia o envías una consulta BYOK' },
        { what: 'Exportaciones PDF y CSV', where: 'Un archivo normal que creas al pedirlo', leaves: 'Cuando lo compartes o guardas. Desde entonces está fuera del almacén' },
        { what: 'Copias de seguridad', where: 'Un archivo cifrado con tu frase de 12+ caracteres', leaves: 'Donde lo guardes. Sin la frase nadie puede abrirlo, ni nosotros' },
        { what: 'Health Connect y Apple Salud', where: 'Se leen localmente con tu permiso, nunca se modifican', leaves: 'Nunca se envían a ningún servidor' },
        { what: 'IA opcional (Local o BYOK)', where: 'Modelos GGUF locales sin conexión; claves BYOK en Keystore / Keychain', leaves: 'Los modelos locales nunca salen del teléfono; BYOK envía solo el texto elegido directo a tu proveedor vía HTTPS' },
        { what: 'Tiendas de apps', where: 'Distribución gratuita en App Store y Google Play', leaves: 'Sin compras ni anuncios; la tienda nunca ve tus registros' },
      ],
      note: 'En Android, el almacén usa AES-256-GCM con Android Keystore. En iPhone, CryptoKit AES-GCM. El permiso INTERNET en Android se usa solo para descargas opcionales de modelos y llamadas BYOK — sin analítica, anuncios ni servidor propio. Todavía no hay auditoría de seguridad independiente.',
      policy: 'Política de privacidad', details: 'Detalles técnicos de privacidad (en inglés)',
    },
    price: {
      amount: 'Gratis',
      title: 'Totalmente gratis. Sin anuncios, sin suscripciones ni pagos.',
      body: 'Vezuna es 100% gratis en App Store y Google Play — sin funciones de pago, sin compras dentro de la app, sin anuncios y sin rastreo. Todas las funciones están incluidas desde el primer día.',
      status: 'Todavía no se puede descargar. No se ha publicado una versión estable.',
      primary: 'Leer la guía de inicio', secondary: 'Seguir el código en GitHub',
    },
    faq: {
      title: 'Preguntas',
      items: [
        { question: '¿Cuándo podré descargarla?', answer: 'Después de la revisión de App Store y Google Play. Ambas fichas están en preparación y no hay enlaces de descarga hasta que termine la revisión.' },
        { question: '¿En qué teléfonos funciona?', answer: 'Android 8.0 o posterior, y iPhone con iOS 18.5 o posterior. No hay versión para Mac ni para computadora.' },
        { question: '¿Vezuna da consejos médicos?', answer: 'No. Organiza registros personales. No diagnostica, no recomienda tratamientos y no cambia dosis. Revisa los valores importados con el informe original y consulta a un profesional.' },
        { question: '¿Qué pasa si pierdo el teléfono?', answer: 'Tus registros existen solo en ese teléfono. Si hiciste una copia de seguridad y recuerdas su frase de contraseña, restáurala en el teléfono nuevo. Sin copia, los registros no se pueden recuperar.' },
        { question: '¿Cómo funciona la IA opcional?', answer: 'La IA es totalmente opcional. Puedes descargar un modelo GGUF verificado con SHA-256 (Qwen 2.5, Gemma 3 o Gemma 4 E2B) para usarlo sin conexión, o conectar tu propia clave de Anthropic, OpenAI o servidor HTTPS compatible. Los registros, exportaciones y copias nunca dependen de IA.' },
        { question: '¿Qué datos de salud importa del dispositivo?', answer: 'Con tu permiso solo lectura, importa pasos, frecuencia cardíaca, peso, presión arterial, SpO2, sueño, pulso en reposo, glucosa, temperatura, respiración, calorías activas, distancia, estatura y grasa corporal desde Health Connect y Apple Salud.' },
        { question: '¿Qué idiomas incluye?', answer: 'Inglés, portugués de Brasil y español. La app sigue el idioma del teléfono.' },
      ],
    },
    footer: {
      tagline: 'Tu salud, en un solo lugar.', docs: 'Documentación', support: 'Soporte', privacy: 'Política de privacidad', source: 'Código fuente', notices: 'Avisos de terceros',
      medical: 'Vezuna organiza registros personales de salud. No sustituye el consejo de un profesional de la salud calificado.',
      licenses: 'Código y arte original bajo MIT. Plus Jakarta Sans y Noto Sans bajo SIL OFL 1.1.',
      openSource: 'Código abierto', screens: 'Pantallas', howItWorks: 'Cómo funciona', localData: 'Datos locales',
    },
    openSource: {
      title: 'El código de la app es MIT.',
      body: 'Vezuna se construye en público bajo licencia MIT para que puedas leerlo, compilarlo y adaptarlo. Fuentes, SDKs, modelos y bibliotecas nativas mantienen sus propios términos.',
      points: [
        'MIT para shared, composeApp, iosApp, tools, scripts, docs y este sitio web.',
        'Términos aparte para Plus Jakarta Sans, Noto Sans, ML Kit, Play Core, modelos y Llamatik.',
        'Se aceptan contribuciones: un cambio por pull request, tres catálogos de texto, solo datos sintéticos.',
      ],
      terms: [
        { term: 'Código de la app', body: 'MIT, en el archivo LICENSE de la raíz del repositorio.' },
        { term: 'Arte original', body: 'MIT en brand/LICENSE, sin derechos de marca registrada.' },
        { term: 'Fuentes', body: 'Plus Jakarta Sans y Noto Sans bajo SIL OFL 1.1, sin relicenciar por MIT.' },
        { term: 'Archivos de modelo', body: 'Nunca en git. Descarga opcional con verificación SHA-256 bajo la licencia de cada modelo.' },
        { term: 'Bibliotecas nativas', body: 'La atribución de Llamatik 2.6.0 sigue siendo una pendiente de publicación.' },
      ],
      cta: 'Leer la página de código abierto', secondary: 'Ver el repositorio',
    },
    explore: {
      title: 'Más en este sitio',
      body: 'Cuatro páginas que van más allá del resumen de arriba.',
      more: 'Leer más',
      cards: [
        { key: 'screens', title: 'Pantallas', body: 'Capturas completas de la app real y qué demuestran.' },
        { key: 'howItWorks', title: 'Cómo funciona', body: 'Del informe en papel al valor confirmado, recordatorios, signos vitales, exportación y copia.' },
        { key: 'localData', title: 'Datos locales', body: 'Dónde se guarda cada registro, qué claves lo protegen y cómo eliminarlo.' },
        { key: 'openSource', title: 'Código abierto', body: 'La licencia MIT, qué cubre, qué no, y cómo compilar la app tú mismo.' },
      ],
    },
  },
};

export interface SupportCopy {
  title: string; intro: string;
  emailTitle: string; emailBody: string;
  generalTitle: string; generalBody: string; action: string;
  securityTitle: string; securityBody: string; securityAction: string; fallback: string;
  warning: string;
}

export const supportCopy: Record<Locale, SupportCopy> = {
  en: {
    title: 'Get help without sharing your records.',
    intro: 'Support is run by the developer on a best-effort basis. There is no response-time commitment.',
    emailTitle: 'Email', emailBody: 'For questions about the app, support, or privacy.',
    generalTitle: 'Questions and bug reports', generalBody: 'Open a GitHub issue. Include the platform, the app version or commit, and the steps that reproduce the problem.', action: 'Open GitHub issues',
    securityTitle: 'Security reports', securityBody: 'Open the repository’s Security tab and choose “Report a vulnerability”. Include the platform, version or commit, reproduction steps, impact, and a suggested fix if you have one. This uses GitHub private vulnerability reporting.', securityAction: 'Open the Security tab',
    fallback: 'If private reporting is unavailable, open a public issue only to ask for a private channel. Leave out vulnerability details and exploit steps.',
    warning: 'Use synthetic examples only. Never attach actual medical documents, screenshots of personal records, vault files, or backups to any support channel.',
  },
  'pt-br': {
    title: 'Peça ajuda sem compartilhar seus registros.',
    intro: 'O suporte é feito pelo desenvolvedor, com melhor esforço. Não há compromisso de tempo de resposta.',
    emailTitle: 'E-mail', emailBody: 'Para dúvidas sobre o app, suporte ou privacidade.',
    generalTitle: 'Dúvidas e problemas', generalBody: 'Abra uma issue no GitHub. Informe a plataforma, a versão do app ou o commit e os passos que reproduzem o problema.', action: 'Abrir issues no GitHub',
    securityTitle: 'Relatórios de segurança', securityBody: 'Na aba Security do repositório, escolha “Report a vulnerability”. Informe plataforma, versão ou commit, passos de reprodução, impacto e uma correção sugerida, se houver. O canal é o relatório privado de vulnerabilidades do GitHub.', securityAction: 'Abrir a aba Security',
    fallback: 'Se o canal privado não estiver disponível, abra uma issue pública só para pedir um canal privado. Deixe de fora detalhes da vulnerabilidade e passos de exploração.',
    warning: 'Use apenas exemplos fictícios. Nunca anexe documentos médicos de pessoas, capturas de registros pessoais, arquivos do cofre ou backups em nenhum canal de suporte.',
  },
  es: {
    title: 'Recibe ayuda sin compartir tus registros.',
    intro: 'El soporte lo atiende el desarrollador con el mejor esfuerzo. No hay compromiso de tiempo de respuesta.',
    emailTitle: 'Correo', emailBody: 'Para preguntas sobre la app, soporte o privacidad.',
    generalTitle: 'Preguntas y errores', generalBody: 'Abre una issue en GitHub. Indica la plataforma, la versión de la app o el commit y los pasos que reproducen el problema.', action: 'Abrir issues en GitHub',
    securityTitle: 'Informes de seguridad', securityBody: 'En la pestaña Security del repositorio, elige “Report a vulnerability”. Indica plataforma, versión o commit, pasos de reproducción, impacto y una corrección sugerida si la tienes. El canal es el informe privado de vulnerabilidades de GitHub.', securityAction: 'Abrir la pestaña Security',
    fallback: 'Si el canal privado no está disponible, abre una issue pública solo para pedir un canal privado. Deja fuera los detalles de la vulnerabilidad y los pasos de explotación.',
    warning: 'Usa solo ejemplos ficticios. Nunca adjuntes documentos médicos reales, capturas de registros personales, archivos del almacenamiento ni copias de seguridad en ningún canal de soporte.',
  },
};
