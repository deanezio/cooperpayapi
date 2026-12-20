import { useState, type FormEvent } from 'react';
import { X } from 'lucide-react';
import type { CooperPayApiClient } from '../api/cooperPayClient';
import type { MerchantRegistrationRequest } from '../types/cooperPay';

const ZAMBIA_PROVINCES = [
  'Lusaka',
  'Copperbelt',
  'Central',
  'Southern',
  'Eastern',
  'Northern',
  'Luapula',
  'Muchinga',
  'North-Western',
  'Western',
];

const PAYMENT_CHANNELS = [
  { value: 'MTN_MOMO_ZM', label: 'MTN MoMo ZM' },
  { value: 'AIRTEL_MONEY_ZM', label: 'Airtel Money ZM' },
  { value: 'ZAMTEL_KWACHA', label: 'Zamtel Kwacha' },
  { value: 'VISA_CARD', label: 'Visa Card' },
  { value: 'MASTERCARD', label: 'Mastercard' },
  { value: 'BANK_TRANSFER_NFS', label: 'Zambia NFS Bank' },
];

interface Props {
  api: CooperPayApiClient;
  onClose: () => void;
  onCreated: (merchantId: string, businessName: string) => void;
}

export function AddMerchantModal({ api, onClose, onCreated }: Props) {
  const [businessName, setBusinessName] = useState('');
  const [tradingName, setTradingName] = useState('');
  const [businessType, setBusinessType] = useState<MerchantRegistrationRequest['businessType']>('LIMITED_COMPANY');
  const [pacra, setPacra] = useState('120260012345');
  const [zraTpin, setZraTpin] = useState(() => `100${Math.floor(1000000 + Math.random() * 8999999)}`);
  const [contactFullName, setContactFullName] = useState('');
  const [contactEmail, setContactEmail] = useState('');
  const [contactPhone, setContactPhone] = useState('0971234567');
  const [physicalAddress, setPhysicalAddress] = useState('Plot 14 Cairo Road');
  const [province, setProvince] = useState('Lusaka');
  const [district, setDistrict] = useState('Lusaka');
  const [websiteUrl, setWebsiteUrl] = useState('');
  const [callbackUrl, setCallbackUrl] = useState('');
  const [defaultAccountName, setDefaultAccountName] = useState('Online Checkout');
  const [defaultChannelType, setDefaultChannelType] =
    useState<MerchantRegistrationRequest['defaultChannelType']>('MOBILE_APP');
  const [channels, setChannels] = useState<string[]>(PAYMENT_CHANNELS.map((c) => c.value));
  const [zraEnabled, setZraEnabled] = useState(true);
  const [bhfId, setBhfId] = useState('000');
  const [dvcSrlNo, setDvcSrlNo] = useState('ZRA-VSDC-0001');
  const [autoApproveSandbox, setAutoApproveSandbox] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');

  const toggleChannel = (val: string) => {
    setChannels((prev) => (prev.includes(val) ? prev.filter((c) => c !== val) : [...prev, val]));
  };

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setError('');
    setSaving(true);
    try {
      const reg = await api.registerMerchant({
        businessName: businessName.trim(),
        tradingName: tradingName.trim() || undefined,
        businessType,
        pacraRegistrationNumber: pacra.trim() || undefined,
        zraTpin: zraTpin.trim(),
        contactFullName: contactFullName.trim(),
        contactEmail: contactEmail.trim(),
        contactPhone: contactPhone.trim(),
        physicalAddress: physicalAddress.trim(),
        province,
        district: district.trim(),
        websiteUrl: websiteUrl.trim() || undefined,
        callbackUrl: callbackUrl.trim() || undefined,
        defaultAccountName: defaultAccountName.trim() || 'Primary Account',
        defaultChannelType,
        requestedPaymentChannels: channels.length ? channels : ['MTN_MOMO_ZM', 'AIRTEL_MONEY_ZM'],
        zraSmartInvoice: {
          enabled: zraEnabled,
          bhfId: bhfId.trim() || '000',
          dvcSrlNo: dvcSrlNo.trim() || undefined,
          vatRegistered: zraEnabled,
        },
      });
      const merchant = reg.data!;
      if (autoApproveSandbox) {
        await api.reviewMerchant(merchant.id, 'SANDBOX_APPROVED', 'Approved via Web Client Add Merchant wizard.');
      }
      onCreated(merchant.id, merchant.businessName);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to create merchant');
    } finally {
      setSaving(false);
    }
  }

  return (
    <div className="modal-overlay" role="dialog" aria-modal="true" aria-label="Add Merchant">
      <div className="modal-box">
        <div className="modal-head">
          <h3 style={{ margin: 0, color: 'var(--orange-deep)' }}>Add New Merchant Business</h3>
          <button type="button" className="btn btn-outline btn-sm" onClick={onClose} aria-label="Close">
            <X size={16} />
          </button>
        </div>

        <form className="modal-content" id="react-add-merchant-form" onSubmit={handleSubmit}>
          {error && <div className="alert alert-err">{error}</div>}

          <div className="grid-2">
            <div className="field">
              <label>Legal Business Name *</label>
              <input
                required
                value={businessName}
                onChange={(e) => setBusinessName(e.target.value)}
                placeholder="e.g. Zambezi Fresh Groceries Ltd"
              />
            </div>
            <div className="field">
              <label>Trading Name</label>
              <input value={tradingName} onChange={(e) => setTradingName(e.target.value)} placeholder="Zambezi Fresh" />
            </div>
          </div>

          <div className="grid-3">
            <div className="field">
              <label>Business Type</label>
              <select
                value={businessType}
                onChange={(e) => setBusinessType(e.target.value as MerchantRegistrationRequest['businessType'])}
              >
                <option value="LIMITED_COMPANY">Limited Company</option>
                <option value="SOLE_PROPRIETORSHIP">Sole Proprietorship</option>
                <option value="PARTNERSHIP">Partnership</option>
                <option value="GOVERNMENT_MDA">Government MDA</option>
                <option value="NGO_TRUST">NGO / Trust</option>
              </select>
            </div>
            <div className="field">
              <label>ZRA TPIN (10 digits) *</label>
              <input
                required
                maxLength={10}
                pattern="\d{10}"
                value={zraTpin}
                onChange={(e) => setZraTpin(e.target.value)}
              />
            </div>
            <div className="field">
              <label>PACRA Reg #</label>
              <input value={pacra} onChange={(e) => setPacra(e.target.value)} />
            </div>
          </div>

          <div className="grid-3">
            <div className="field">
              <label>Contact Full Name *</label>
              <input
                required
                value={contactFullName}
                onChange={(e) => setContactFullName(e.target.value)}
                placeholder="Mutale Phiri"
              />
            </div>
            <div className="field">
              <label>Contact Email *</label>
              <input
                required
                type="email"
                value={contactEmail}
                onChange={(e) => setContactEmail(e.target.value)}
                placeholder="finance@business.co.zm"
              />
            </div>
            <div className="field">
              <label>Zambian Phone *</label>
              <input required value={contactPhone} onChange={(e) => setContactPhone(e.target.value)} />
            </div>
          </div>

          <div className="grid-3">
            <div className="field">
              <label>Physical Address *</label>
              <input required value={physicalAddress} onChange={(e) => setPhysicalAddress(e.target.value)} />
            </div>
            <div className="field">
              <label>Province</label>
              <select value={province} onChange={(e) => setProvince(e.target.value)}>
                {ZAMBIA_PROVINCES.map((p) => (
                  <option key={p} value={p}>
                    {p}
                  </option>
                ))}
              </select>
            </div>
            <div className="field">
              <label>District *</label>
              <input required value={district} onChange={(e) => setDistrict(e.target.value)} />
            </div>
          </div>

          <div className="grid-3">
            <div className="field">
              <label>Default Account Name *</label>
              <input required value={defaultAccountName} onChange={(e) => setDefaultAccountName(e.target.value)} />
            </div>
            <div className="field">
              <label>Channel Type</label>
              <select
                value={defaultChannelType}
                onChange={(e) =>
                  setDefaultChannelType(e.target.value as MerchantRegistrationRequest['defaultChannelType'])
                }
              >
                <option value="MOBILE_APP">Mobile App</option>
                <option value="WEBSITE">Website</option>
                <option value="POS">Retail POS</option>
                <option value="API_BACKEND">API Backend</option>
                <option value="GOVERNMENT_MDA">Government MDA</option>
              </select>
            </div>
            <div className="field">
              <label>Website URL</label>
              <input type="url" value={websiteUrl} onChange={(e) => setWebsiteUrl(e.target.value)} placeholder="https://..." />
            </div>
          </div>

          <div className="field">
            <label>Webhook / Callback URL</label>
            <input
              type="url"
              value={callbackUrl}
              onChange={(e) => setCallbackUrl(e.target.value)}
              placeholder="https://api.yourbusiness.co.zm/webhooks/cooper-pay"
            />
          </div>

          <div className="field">
            <label>Payment Channels</label>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 12, paddingTop: 4 }}>
              {PAYMENT_CHANNELS.map((c) => (
                <label
                  key={c.value}
                  style={{ display: 'inline-flex', alignItems: 'center', gap: 6, textTransform: 'none', color: 'var(--text)', fontWeight: 500, cursor: 'pointer' }}
                >
                  <input
                    type="checkbox"
                    checked={channels.includes(c.value)}
                    onChange={() => toggleChannel(c.value)}
                    style={{ width: 'auto', accentColor: 'var(--orange)' }}
                  />
                  {c.label}
                </label>
              ))}
            </div>
          </div>

          <div className="grid-3">
            <div className="field">
              <label>ZRA Smart Invoice</label>
              <label style={{ display: 'flex', alignItems: 'center', gap: 6, textTransform: 'none', color: 'var(--text)', paddingTop: 8 }}>
                <input
                  type="checkbox"
                  checked={zraEnabled}
                  onChange={(e) => setZraEnabled(e.target.checked)}
                  style={{ width: 'auto', accentColor: 'var(--orange)' }}
                />
                Enable Auto-Fiscalization
              </label>
            </div>
            <div className="field">
              <label>ZRA Branch ID (bhfId)</label>
              <input maxLength={3} value={bhfId} onChange={(e) => setBhfId(e.target.value)} />
            </div>
            <div className="field">
              <label>VSDC Device Serial</label>
              <input value={dvcSrlNo} onChange={(e) => setDvcSrlNo(e.target.value)} />
            </div>
          </div>

          <div style={{ background: 'var(--orange-soft)', border: '1px solid var(--orange-border)', borderRadius: 10, padding: 12 }}>
            <label style={{ display: 'flex', alignItems: 'center', gap: 8, cursor: 'pointer', fontSize: 13.5, fontWeight: 600 }}>
              <input
                type="checkbox"
                checked={autoApproveSandbox}
                onChange={(e) => setAutoApproveSandbox(e.target.checked)}
                style={{ width: 'auto', accentColor: 'var(--orange)' }}
              />
              Auto-approve for Sandbox UAT immediately (provisions Public &amp; Signing keys)
            </label>
          </div>
        </form>

        <div className="modal-foot">
          <button type="button" className="btn btn-outline" onClick={onClose}>
            Cancel
          </button>
          <button type="submit" form="react-add-merchant-form" className="btn btn-primary" disabled={saving}>
            {saving ? 'Registering...' : 'Create Merchant'}
          </button>
        </div>
      </div>
    </div>
  );
}
