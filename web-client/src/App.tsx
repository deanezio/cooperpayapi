import { useMemo, useState } from 'react';
import { Building2, CreditCard, FileCheck2, Receipt, Settings, Store, Wallet } from 'lucide-react';
import { CooperPayApiClient, DEFAULT_SETTINGS, loadSettings, saveSettings } from './api/cooperPayClient';
import { CustomerCheckoutView } from './components/CustomerCheckoutView';
import { MerchantsPanel } from './components/MerchantsPanel';
import { TransactionsPanel } from './components/TransactionsPanel';
import { WalletsPanel } from './components/WalletsPanel';
import { ZraPanel } from './components/ZraPanel';
import type { CooperPaySettings } from './types/cooperPay';

type AppMode = 'customer' | 'merchant';
type MerchantTab = 'merchants' | 'wallets' | 'transactions' | 'zra' | 'settings';

export function App() {
  const [mode, setMode] = useState<AppMode>('customer');
  const [merchantTab, setMerchantTab] = useState<MerchantTab>('merchants');
  const [settings, setSettings] = useState<CooperPaySettings>(loadSettings);
  const [draft, setDraft] = useState<CooperPaySettings>(settings);
  const [savedMsg, setSavedMsg] = useState('');

  const api = useMemo(() => new CooperPayApiClient(settings), [settings]);

  function applySettings(next: CooperPaySettings) {
    setSettings(next);
    setDraft(next);
    saveSettings(next);
    setSavedMsg('Connection & API keys updated.');
    setTimeout(() => setSavedMsg(''), 3000);
  }

  return (
    <div>
      <header className="app-header">
        <div className="brand-wrap">
          <span className="brand-logo">CP</span>
          <span>Cooper Pay</span>
        </div>

        <div className="mode-switch">
          <button
            type="button"
            className={`mode-btn ${mode === 'customer' ? 'active' : ''}`}
            onClick={() => setMode('customer')}
          >
            <CreditCard size={16} /> Customer Checkout
          </button>
          <button
            type="button"
            className={`mode-btn ${mode === 'merchant' ? 'active' : ''}`}
            onClick={() => setMode('merchant')}
          >
            <Store size={16} /> Merchant Portal
          </button>
        </div>
      </header>

      <main className="container">
        {mode === 'customer' ? (
          <CustomerCheckoutView api={api} />
        ) : (
          <div>
            <nav className="subnav">
              <button
                type="button"
                className={`subnav-btn ${merchantTab === 'merchants' ? 'active' : ''}`}
                onClick={() => setMerchantTab('merchants')}
              >
                <Building2 size={15} /> Merchants &amp; Add Merchant
              </button>
              <button
                type="button"
                className={`subnav-btn ${merchantTab === 'wallets' ? 'active' : ''}`}
                onClick={() => setMerchantTab('wallets')}
              >
                <Wallet size={15} /> Wallets &amp; Transfers
              </button>
              <button
                type="button"
                className={`subnav-btn ${merchantTab === 'transactions' ? 'active' : ''}`}
                onClick={() => setMerchantTab('transactions')}
              >
                <Receipt size={15} /> Transactions &amp; Refunds
              </button>
              <button
                type="button"
                className={`subnav-btn ${merchantTab === 'zra' ? 'active' : ''}`}
                onClick={() => setMerchantTab('zra')}
              >
                <FileCheck2 size={15} /> ZRA Smart Invoice
              </button>
              <button
                type="button"
                className={`subnav-btn ${merchantTab === 'settings' ? 'active' : ''}`}
                onClick={() => setMerchantTab('settings')}
              >
                <Settings size={15} /> API Settings
              </button>
            </nav>

            {merchantTab === 'merchants' && (
              <MerchantsPanel
                api={api}
                onApplyKeys={(publicKey, secretKey) => applySettings({ ...settings, publicKey, secretKey })}
              />
            )}
            {merchantTab === 'wallets' && <WalletsPanel api={api} />}
            {merchantTab === 'transactions' && <TransactionsPanel api={api} />}
            {merchantTab === 'zra' && <ZraPanel api={api} />}
            {merchantTab === 'settings' && (
              <div className="card" style={{ maxWidth: 680 }}>
                <div className="card-banner">Gateway Connection &amp; API Credentials</div>
                <div className="card-body">
                  {savedMsg && <div className="alert alert-ok">{savedMsg}</div>}
                  <div className="field">
                    <label>Cooper Pay Gateway Base URL</label>
                    <input value={draft.baseUrl} onChange={(e) => setDraft({ ...draft, baseUrl: e.target.value })} />
                  </div>
                  <div className="field">
                    <label>Public Key (public-key)</label>
                    <input
                      className="mono"
                      value={draft.publicKey}
                      onChange={(e) => setDraft({ ...draft, publicKey: e.target.value })}
                    />
                  </div>
                  <div className="field">
                    <label>Secret Key (secret-key)</label>
                    <input
                      type="password"
                      className="mono"
                      value={draft.secretKey}
                      onChange={(e) => setDraft({ ...draft, secretKey: e.target.value })}
                    />
                  </div>
                  <div className="field">
                    <label>Compliance Admin Key (x-admin-api-key)</label>
                    <input
                      type="password"
                      className="mono"
                      value={draft.adminApiKey}
                      onChange={(e) => setDraft({ ...draft, adminApiKey: e.target.value })}
                    />
                  </div>
                  <div style={{ display: 'flex', gap: 10 }}>
                    <button type="button" className="btn btn-primary" onClick={() => applySettings(draft)}>
                      Save Settings
                    </button>
                    <button type="button" className="btn btn-outline" onClick={() => applySettings(DEFAULT_SETTINGS)}>
                      Reset Sandbox Demo
                    </button>
                  </div>
                </div>
              </div>
            )}
          </div>
        )}
      </main>
    </div>
  );
}
