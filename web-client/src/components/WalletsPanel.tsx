import { useEffect, useState } from 'react';
import { ArrowRightLeft, RefreshCw } from 'lucide-react';
import type { CooperPayApiClient } from '../api/cooperPayClient';
import type { MerchantWalletDto } from '../types/cooperPay';

interface Props {
  api: CooperPayApiClient;
}

export function WalletsPanel({ api }: Props) {
  const [wallets, setWallets] = useState<MerchantWalletDto[]>([]);
  const [currency, setCurrency] = useState('ZMW');
  const [source, setSource] = useState('MERCHANT_COLLECTION');
  const [dest, setDest] = useState('MERCHANT_PAYOUT');
  const [amount, setAmount] = useState('250.00');
  const [reference, setReference] = useState('Provision payout wallet');
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');

  async function load() {
    setError('');
    try {
      const res = await api.getWalletBalances();
      setWallets(res.data?.merchant_wallets || []);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load wallet balances');
    }
  }

  async function transfer() {
    setError('');
    setNotice('');
    const amt = parseFloat(amount);
    if (!amt || amt <= 0) return setError('Enter a positive transfer amount.');
    if (source === dest) return setError('Choose two different wallets.');
    try {
      const res = await api.transferWalletFunds({
        currency,
        source_wallet_type: source,
        destination_wallet_type: dest,
        amount_minor: Math.round(amt * 100),
        reference: reference.trim() || undefined,
      });
      setNotice(res.message);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Transfer failed');
    }
  }

  useEffect(() => {
    load();
  }, [api]);

  return (
    <div>
      {error && <div className="alert alert-err">{error}</div>}
      {notice && <div className="alert alert-ok">{notice}</div>}

      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 14 }}>
        <h3 style={{ margin: 0 }}>Merchant Wallet Balances</h3>
        <button type="button" className="btn btn-outline btn-sm" onClick={load}>
          <RefreshCw size={14} /> Refresh
        </button>
      </div>

      <div className="grid-3" style={{ marginBottom: 20 }}>
        {wallets.map((w) => {
          const cls =
            w.wallet_type === 'MERCHANT_PAYOUT'
              ? 'payout'
              : w.wallet_type === 'SERVICE_PAYMENTS'
                ? 'service'
                : '';
          return (
            <div key={`${w.currency}-${w.wallet_type}`} className={`wallet-card ${cls}`}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <strong style={{ fontSize: 13 }}>{w.wallet_type.replace(/_/g, ' ')}</strong>
                <span className="badge badge-info">{w.currency}</span>
              </div>
              <div className="muted" style={{ marginTop: 6 }}>
                Available Balance
              </div>
              <div className="wallet-amount">
                {w.currency} {w.available_balance.toLocaleString(undefined, { minimumFractionDigits: 2 })}
              </div>
              <div className="kv-row">
                <span className="muted">Actual</span>
                <strong>
                  {w.currency} {w.actual_balance.toFixed(2)}
                </strong>
              </div>
              <div className="kv-row">
                <span className="muted">Uncleared</span>
                <strong>
                  {w.currency} {w.uncleared_balance.toFixed(2)}
                </strong>
              </div>
              <div className="kv-row">
                <span className="muted">Card Reserve (10%)</span>
                <strong>
                  {w.currency} {w.reserve_balance.toFixed(2)}
                </strong>
              </div>
            </div>
          );
        })}
      </div>

      <div className="card">
        <div className="card-banner">
          <span>Transfer Between Wallets</span>
          <ArrowRightLeft size={16} />
        </div>
        <div className="card-body">
          <div className="grid-3">
            <div className="field">
              <label>Currency</label>
              <select value={currency} onChange={(e) => setCurrency(e.target.value)}>
                <option value="ZMW">ZMW</option>
                <option value="USD">USD</option>
              </select>
            </div>
            <div className="field">
              <label>Source Wallet</label>
              <select value={source} onChange={(e) => setSource(e.target.value)}>
                <option value="MERCHANT_COLLECTION">MERCHANT_COLLECTION</option>
                <option value="MERCHANT_PAYOUT">MERCHANT_PAYOUT</option>
                <option value="SERVICE_PAYMENTS">SERVICE_PAYMENTS</option>
              </select>
            </div>
            <div className="field">
              <label>Destination Wallet</label>
              <select value={dest} onChange={(e) => setDest(e.target.value)}>
                <option value="MERCHANT_PAYOUT">MERCHANT_PAYOUT</option>
                <option value="SERVICE_PAYMENTS">SERVICE_PAYMENTS</option>
                <option value="MERCHANT_COLLECTION">MERCHANT_COLLECTION</option>
              </select>
            </div>
          </div>
          <div className="grid-2">
            <div className="field">
              <label>Amount</label>
              <input type="number" step="0.01" value={amount} onChange={(e) => setAmount(e.target.value)} />
            </div>
            <div className="field">
              <label>Reference</label>
              <input value={reference} onChange={(e) => setReference(e.target.value)} />
            </div>
          </div>
          <button type="button" className="btn btn-primary" onClick={transfer}>
            Execute Transfer
          </button>
        </div>
      </div>
    </div>
  );
}
