import { useEffect, useState } from 'react';
import { KeyRound, Plus, RefreshCw, ShieldCheck } from 'lucide-react';
import type { CooperPayApiClient } from '../api/cooperPayClient';
import type {
  MerchantOnboardingProfileDto,
  MerchantSummaryDto,
  ProvisionedCredentialDto,
} from '../types/cooperPay';
import { AddMerchantModal } from './AddMerchantModal';

interface Props {
  api: CooperPayApiClient;
  onApplyKeys: (publicKey: string, secretKey: string) => void;
}

export function MerchantsPanel({ api, onApplyKeys }: Props) {
  const [merchants, setMerchants] = useState<MerchantSummaryDto[]>([]);
  const [selected, setSelected] = useState<MerchantOnboardingProfileDto | null>(null);
  const [search, setSearch] = useState('');
  const [showAdd, setShowAdd] = useState(false);
  const [newAccName, setNewAccName] = useState('');
  const [newAccChannel, setNewAccChannel] = useState('WEBSITE');
  const [generatedCred, setGeneratedCred] = useState<ProvisionedCredentialDto | null>(null);
  const [loading, setLoading] = useState(false);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');

  async function refreshList() {
    setLoading(true);
    setError('');
    try {
      const res = await api.listMerchants(search);
      setMerchants(res.data || []);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load merchants');
    } finally {
      setLoading(false);
    }
  }

  async function inspectMerchant(id: string) {
    setError('');
    try {
      const res = await api.getMerchant(id);
      setSelected(res.data!);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load merchant profile');
    }
  }

  async function approve(decision: 'SANDBOX_APPROVED' | 'APPROVED_LIVE') {
    if (!selected) return;
    setError('');
    try {
      await api.reviewMerchant(selected.id, decision, `Updated to ${decision} from Web Portal`);
      setNotice(`Merchant updated to ${decision}.`);
      await inspectMerchant(selected.id);
      await refreshList();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Approval failed');
    }
  }

  async function addChannelAccount() {
    if (!selected || !newAccName.trim()) return;
    setError('');
    try {
      await api.createMerchantAccount(selected.id, {
        accountName: newAccName.trim(),
        channelType: newAccChannel,
        settlementCurrency: 'ZMW',
        zraBranchId: '001',
        smartInvoiceEnabled: true,
      });
      setNewAccName('');
      setNotice('Channel account added.');
      await inspectMerchant(selected.id);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to add account');
    }
  }

  async function rotateKeys(accountId: string, allKeys: boolean) {
    if (!selected) return;
    setError('');
    try {
      const res = allKeys
        ? await api.generateNewKeys(selected.id, accountId, 'SANDBOX')
        : await api.generateSecretKey(selected.id, accountId, 'SANDBOX');
      setGeneratedCred(res.data!);
      await inspectMerchant(selected.id);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Key generation failed');
    }
  }

  useEffect(() => {
    refreshList();
  }, []);

  return (
    <div>
      {error && <div className="alert alert-err">{error}</div>}
      {notice && <div className="alert alert-ok">{notice}</div>}

      {generatedCred && (
        <div className="card" style={{ borderColor: 'var(--orange)' }}>
          <div className="card-banner">
            <span>New Sandbox Credentials Generated (Copy Now!)</span>
            <button type="button" className="btn btn-outline btn-sm" onClick={() => setGeneratedCred(null)}>
              I Saved My Keys
            </button>
          </div>
          <div className="card-body">
            <div className="kv-row">
              <span className="muted">Public Key</span>
              <strong className="mono">{generatedCred.publicKey}</strong>
            </div>
            <div className="kv-row">
              <span className="muted">Signing Key</span>
              <strong className="mono">{generatedCred.signingKey}</strong>
            </div>
            {generatedCred.secretKey && (
              <div className="kv-row">
                <span className="muted">Secret Key (shown once)</span>
                <strong className="mono" style={{ color: 'var(--orange-deep)' }}>
                  {generatedCred.secretKey}
                </strong>
              </div>
            )}
            {generatedCred.secretKey && (
              <button
                type="button"
                className="btn btn-primary btn-sm"
                style={{ marginTop: 12 }}
                onClick={() => {
                  onApplyKeys(generatedCred.publicKey, generatedCred.secretKey!);
                  setNotice('Switched active Web Portal credentials to this account.');
                }}
              >
                Use These Keys in Portal Now
              </button>
            )}
          </div>
        </div>
      )}

      {selected ? (
        <div className="card">
          <div className="card-banner">
            <span>
              {selected.businessName} ({selected.merchantCode})
            </span>
            <div style={{ display: 'flex', gap: 8 }}>
              {selected.status !== 'SANDBOX_APPROVED' && selected.status !== 'APPROVED_LIVE' && (
                <button type="button" className="btn btn-ok btn-sm" onClick={() => approve('SANDBOX_APPROVED')}>
                  <ShieldCheck size={14} /> Approve Sandbox
                </button>
              )}
              {selected.status !== 'APPROVED_LIVE' && (
                <button type="button" className="btn btn-outline btn-sm" onClick={() => approve('APPROVED_LIVE')}>
                  Approve Live
                </button>
              )}
              <button type="button" className="btn btn-outline btn-sm" onClick={() => setSelected(null)}>
                Back to Directory
              </button>
            </div>
          </div>
          <div className="card-body">
            <div className="grid-3" style={{ marginBottom: 18 }}>
              <div>
                <div className="muted">ZRA TPIN</div>
                <strong className="mono">{selected.zraTpin}</strong>
              </div>
              <div>
                <div className="muted">Primary Contact</div>
                <strong>{selected.contactFullName}</strong>
                <div className="muted">{selected.contactEmail}</div>
              </div>
              <div>
                <div className="muted">Status</div>
                <span className="badge badge-ok">{selected.status}</span>
              </div>
            </div>

            <h4 style={{ margin: '12px 0 10px' }}>Channel Accounts &amp; API Credentials</h4>
            <div style={{ display: 'flex', gap: 8, marginBottom: 14, flexWrap: 'wrap' }}>
              <input
                style={{ padding: '8px 12px', borderRadius: 8, border: '1.5px solid #e6d4c8', minWidth: 220 }}
                placeholder="New channel account name (e.g. Lusaka POS)"
                value={newAccName}
                onChange={(e) => setNewAccName(e.target.value)}
              />
              <select
                style={{ padding: '8px 12px', borderRadius: 8, border: '1.5px solid #e6d4c8' }}
                value={newAccChannel}
                onChange={(e) => setNewAccChannel(e.target.value)}
              >
                <option value="WEBSITE">Website</option>
                <option value="MOBILE_APP">Mobile App</option>
                <option value="POS">POS</option>
                <option value="API_BACKEND">API Backend</option>
              </select>
              <button type="button" className="btn btn-primary btn-sm" onClick={addChannelAccount}>
                <Plus size={14} /> Add Account
              </button>
            </div>

            <div style={{ overflowX: 'auto' }}>
              <table>
                <thead>
                  <tr>
                    <th>Account</th>
                    <th>Channel</th>
                    <th>ZRA Branch</th>
                    <th>Active Public Key (Sandbox)</th>
                    <th>Key Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {selected.accounts.map((acc) => {
                    const activeCred = selected.credentials
                      .filter((c) => c.accountId === acc.id && c.environment === 'SANDBOX' && c.status === 'ACTIVE')
                      .slice(-1)[0];
                    return (
                      <tr key={acc.id}>
                        <td>
                          <strong>{acc.accountName}</strong>
                          <div className="muted mono">{acc.accountCode}</div>
                        </td>
                        <td>{acc.channelType}</td>
                        <td className="mono">{acc.zraBranchId}</td>
                        <td className="mono">{activeCred ? activeCred.publicKey : 'Not provisioned'}</td>
                        <td style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                          <button
                            type="button"
                            className="btn btn-outline btn-sm"
                            onClick={() => rotateKeys(acc.id, false)}
                          >
                            <KeyRound size={13} /> New Secret Key
                          </button>
                          <button
                            type="button"
                            className="btn btn-primary btn-sm"
                            onClick={() => rotateKeys(acc.id, true)}
                          >
                            Rotate All Keys
                          </button>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </div>
        </div>
      ) : (
        <div className="card">
          <div className="card-banner">
            <span>Registered Cooper Pay Merchants</span>
            <button type="button" className="btn btn-outline btn-sm" onClick={() => setShowAdd(true)}>
              <Plus size={14} /> Add Merchant
            </button>
          </div>
          <div className="card-body">
            <div style={{ display: 'flex', gap: 8, marginBottom: 16, flexWrap: 'wrap' }}>
              <input
                style={{ flex: 1, minWidth: 220, padding: '9px 12px', borderRadius: 9, border: '1.5px solid #e6d4c8' }}
                placeholder="Search by business name, TPIN, email, or code..."
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                onKeyDown={(e) => e.key === 'Enter' && refreshList()}
              />
              <button type="button" className="btn btn-outline" onClick={refreshList} disabled={loading}>
                <RefreshCw size={15} /> Refresh
              </button>
              <button type="button" className="btn btn-primary" onClick={() => setShowAdd(true)}>
                <Plus size={15} /> Add Merchant
              </button>
            </div>

            <div style={{ overflowX: 'auto' }}>
              <table>
                <thead>
                  <tr>
                    <th>Business Name</th>
                    <th>ZRA TPIN</th>
                    <th>Contact</th>
                    <th>Smart Invoice</th>
                    <th>Status</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {merchants.length === 0 ? (
                    <tr>
                      <td colSpan={6} className="muted">
                        No merchants found. Click <strong>+ Add Merchant</strong> to onboard one.
                      </td>
                    </tr>
                  ) : (
                    merchants.map((m) => (
                      <tr key={m.id}>
                        <td>
                          <strong>{m.businessName}</strong>
                          <div className="muted mono">{m.merchantCode}</div>
                        </td>
                        <td className="mono">{m.zraTpin}</td>
                        <td>
                          {m.contactFullName}
                          <div className="muted">{m.contactEmail}</div>
                        </td>
                        <td>
                          <span className={`badge ${m.smartInvoiceEnabled ? 'badge-ok' : 'badge-warn'}`}>
                            {m.smartInvoiceEnabled ? 'Enabled' : 'Off'}
                          </span>
                        </td>
                        <td>
                          <span
                            className={`badge ${
                              m.status === 'SANDBOX_APPROVED' || m.status === 'APPROVED_LIVE'
                                ? 'badge-ok'
                                : 'badge-warn'
                            }`}
                          >
                            {m.status}
                          </span>
                        </td>
                        <td>
                          <button
                            type="button"
                            className="btn btn-outline btn-sm"
                            onClick={() => inspectMerchant(m.id)}
                          >
                            Manage
                          </button>
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </div>
      )}

      {showAdd && (
        <AddMerchantModal
          api={api}
          onClose={() => setShowAdd(false)}
          onCreated={async (id, name) => {
            setShowAdd(false);
            setNotice(`Merchant "${name}" created!`);
            await refreshList();
            await inspectMerchant(id);
          }}
        />
      )}
    </div>
  );
}
