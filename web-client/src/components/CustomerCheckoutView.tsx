import { useState } from 'react';
import { Building2, CheckCircle2, CreditCard, Landmark, Smartphone } from 'lucide-react';
import type { CooperPayApiClient } from '../api/cooperPayClient';
import type { CollectionTransactionDto, PaymentIntentDto, PrnLookupResponse } from '../types/cooperPay';
import { ZraReceiptCard } from './ZraReceiptCard';

type RailTab = 'momo' | 'card' | 'prn' | 'bank';

interface Props {
  api: CooperPayApiClient;
}

function normalizeZm(raw: string): string {
  const d = raw.replace(/[^\d]/g, '');
  if (d.startsWith('260') && d.length === 12) return d;
  if (d.startsWith('0') && d.length === 10) return '260' + d.slice(1);
  if (d.length === 9) return '260' + d;
  return d;
}

function detectZmNetwork(raw: string) {
  const msisdn = normalizeZm(raw);
  const pfx = msisdn.startsWith('260') ? msisdn.slice(3, 5) : '';
  if (pfx === '96' || pfx === '76') return { code: 'mtn_momo_zm', label: 'MTN MoMo ZM (*115#)' };
  if (pfx === '97' || pfx === '77') return { code: 'airtel_money_zm', label: 'Airtel Money ZM (*115#)' };
  if (pfx === '95' || pfx === '75') return { code: 'zamtel_kwacha_zm', label: 'Zamtel Kwacha (*344#)' };
  return null;
}

export function CustomerCheckoutView({ api }: Props) {
  const [tab, setTab] = useState<RailTab>('momo');
  const [amount, setAmount] = useState('400.00');
  const [currency, setCurrency] = useState<'ZMW' | 'USD'>('ZMW');
  const [customerName, setCustomerName] = useState('Chanda Mwansa');
  const [customerEmail, setCustomerEmail] = useState('chanda@example.com');
  const [description, setDescription] = useState('Order #CP-2026');
  const [chargeCustomer, setChargeCustomer] = useState(false);

  // Mobile Money
  const [momoPhone, setMomoPhone] = useState('260961000001');
  // Card
  const [cardNumber, setCardNumber] = useState('4242 4242 4242 4242');
  const [expMonth, setExpMonth] = useState('12');
  const [expYear, setExpYear] = useState('2030');
  const [cvc, setCvc] = useState('424');
  // PRN
  const [prn, setPrn] = useState('2250000001301');
  const [prnPhone, setPrnPhone] = useState('260971000001');
  const [prnLookup, setPrnLookup] = useState<PrnLookupResponse | null>(null);
  // Bank / Wallet
  const [altRail, setAltRail] = useState<'BANK_TRANSFER' | 'COOPER_WALLET' | 'GOOGLE_PAY' | 'APPLE_PAY'>('BANK_TRANSFER');
  const [bankName, setBankName] = useState('Zanaco Bank Zambia');
  const [walletHandle, setWalletHandle] = useState('chanda@cooperpay.co.zm');

  // Flow states
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [pendingColRef, setPendingColRef] = useState<{
    internalRef: string;
    charge: number;
    total: number;
    msisdn: string;
    network: string;
  } | null>(null);
  const [pendingIntent, setPendingIntent] = useState<PaymentIntentDto | null>(null);
  const [otpInput, setOtpInput] = useState('123456');

  const [completedCollection, setCompletedCollection] = useState<CollectionTransactionDto | null>(null);
  const [completedIntent, setCompletedIntent] = useState<PaymentIntentDto | null>(null);

  const detectedNet = detectZmNetwork(momoPhone);

  function resetAll() {
    setError('');
    setPendingColRef(null);
    setPendingIntent(null);
    setCompletedCollection(null);
    setCompletedIntent(null);
  }

  async function startMomo() {
    setError('');
    const numAmt = parseFloat(amount);
    if (!numAmt || numAmt <= 0) return setError('Enter a valid amount.');
    if (currency !== 'ZMW') return setError('Zambian Mobile Money collections require ZMW.');
    if (!detectedNet) return setError('Enter a valid Zambian number (096/076, 097/077, or 095/075).');

    setBusy(true);
    try {
      const msisdn = normalizeZm(momoPhone);
      const res = await api.initializeCollection({
        merchant_reference: 'auto',
        transaction_method: 'MOBILE_MONEY',
        currency: 'ZMW',
        amount: numAmt,
        provider_code: detectedNet.code,
        msisdn,
        customer_name: customerName,
        customer_email: customerEmail,
        description,
        charge_customer: chargeCustomer,
        require_confirmation: true,
      });
      const ack = res.data!;
      setPendingColRef({
        internalRef: ack.internal_reference,
        charge: ack.transaction_charge ?? 0,
        total: ack.transaction_amount ?? numAmt,
        msisdn,
        network: detectedNet.label,
      });
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to initialize Mobile Money');
    } finally {
      setBusy(false);
    }
  }

  async function confirmMomo() {
    if (!pendingColRef) return;
    setBusy(true);
    setError('');
    try {
      await api.confirmCollection(pendingColRef.internalRef);
      const detail = await api.getCollection(pendingColRef.internalRef);
      setCompletedCollection(detail.data!);
      setPendingColRef(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Confirmation failed');
    } finally {
      setBusy(false);
    }
  }

  async function runIntent(paymentMethod: Record<string, unknown>) {
    setError('');
    const numAmt = parseFloat(amount);
    if (!numAmt || numAmt <= 0) return setError('Enter a valid amount.');
    setBusy(true);
    try {
      const created = await api.createPaymentIntent({
        amountMinor: Math.round(numAmt * 100),
        currency,
        captureMethod: 'AUTOMATIC',
        description,
        customerName,
        customerEmail,
      });
      const pi = created.data!;
      const confirmed = await api.confirmPaymentIntent(pi.id, {
        clientSecret: pi.clientSecret,
        paymentMethod,
      });
      const result = confirmed.data!;
      if (result.status === 'REQUIRES_ACTION' && result.nextAction) {
        setPendingIntent(result);
        setOtpInput(result.nextAction.type === 'THREE_DS_CHALLENGE' ? '123456' : '1234');
      } else {
        setCompletedIntent(result);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Payment failed');
    } finally {
      setBusy(false);
    }
  }

  async function completeIntentAction() {
    if (!pendingIntent?.nextAction) return;
    setBusy(true);
    setError('');
    try {
      const res = await api.completePaymentAction(pendingIntent.id, {
        clientSecret: pendingIntent.clientSecret,
        challengeId: pendingIntent.nextAction.challengeId,
        otpOrPin: otpInput.trim() || undefined,
        approved: true,
      });
      setCompletedIntent(res.data!);
      setPendingIntent(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Verification failed');
    } finally {
      setBusy(false);
    }
  }

  async function checkPrn() {
    setError('');
    setBusy(true);
    try {
      const res = await api.lookupPrn(prn.trim());
      setPrnLookup(res.data!);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'PRN lookup failed');
    } finally {
      setBusy(false);
    }
  }

  async function payPrn() {
    setError('');
    const net = detectZmNetwork(prnPhone);
    if (!net) return setError('Enter a valid Zambian Mobile Money number for PRN settlement.');
    setBusy(true);
    try {
      const res = await api.collectForPaymentPrn({
        prn: prn.trim(),
        merchant_reference: 'auto',
        transaction_method: 'MOBILE_MONEY',
        currency: 'ZMW',
        amount: parseFloat(amount) || 250,
        provider_code: net.code,
        msisdn: normalizeZm(prnPhone),
        customer_name: customerName,
        customer_email: customerEmail,
        description: `ZRA PRN Settlement (${prn.trim()})`,
        charge_customer: chargeCustomer,
        require_confirmation: false,
      });
      const detail = await api.getCollection(res.data!.internal_reference);
      setCompletedCollection(detail.data!);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'PRN settlement failed');
    } finally {
      setBusy(false);
    }
  }

  const receipt = completedCollection?.zra_fiscal_receipt || completedIntent?.zraFiscalReceipt;

  return (
    <div className="checkout-center">
      <div className="card">
        <div
          style={{
            background: 'linear-gradient(135deg, #f26522 0%, #ff7c36 55%, #ff964f 100%)',
            color: '#fff',
            padding: '22px 24px',
          }}
        >
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <strong style={{ fontSize: 18 }}>Cooper Pay Checkout</strong>
            <span className="badge" style={{ background: '#fff', color: '#f26522' }}>
              SANDBOX
            </span>
          </div>
          <div style={{ opacity: 0.92, fontSize: 13.5, marginTop: 6 }}>{description || 'Merchant Order'}</div>
          <div style={{ fontSize: 28, fontWeight: 900, marginTop: 6 }}>
            {currency} {(parseFloat(amount) || 0).toFixed(2)}
          </div>
        </div>

        <div className="card-body">
          {error && <div className="alert alert-err">{error}</div>}

          {/* COMPLETED RECEIPT */}
          {(completedCollection || completedIntent) && (
            <div>
              <div
                className={`alert ${
                  (completedCollection?.transaction_status === 'COMPLETED' ||
                    completedIntent?.status === 'SUCCEEDED' ||
                    completedIntent?.status === 'REQUIRES_CAPTURE')
                    ? 'alert-ok'
                    : 'alert-err'
                }`}
                style={{ display: 'flex', alignItems: 'center', gap: 8 }}
              >
                <CheckCircle2 size={18} />
                {completedCollection
                  ? `${completedCollection.transaction_status} — ${completedCollection.status_message}`
                  : `${completedIntent!.status}${completedIntent!.failureMessage ? `: ${completedIntent!.failureMessage}` : ''}`}
              </div>

              {completedCollection && (
                <div>
                  <div className="kv-row">
                    <span className="muted">Internal Ref</span>
                    <strong className="mono">{completedCollection.internal_reference}</strong>
                  </div>
                  <div className="kv-row">
                    <span className="muted">Provider</span>
                    <strong>{completedCollection.institution_name}</strong>
                  </div>
                  <div className="kv-row">
                    <span className="muted">Total Paid</span>
                    <strong>
                      {completedCollection.transaction_currency} {completedCollection.transaction_amount.toFixed(2)}
                    </strong>
                  </div>
                  {completedCollection.prn && (
                    <div className="kv-row">
                      <span className="muted">PRN</span>
                      <strong className="mono">
                        {completedCollection.prn} ({completedCollection.prn_status})
                      </strong>
                    </div>
                  )}
                </div>
              )}

              {completedIntent && (
                <div>
                  <div className="kv-row">
                    <span className="muted">Payment Intent</span>
                    <strong className="mono">{completedIntent.id}</strong>
                  </div>
                  <div className="kv-row">
                    <span className="muted">Method</span>
                    <strong>{completedIntent.paymentMethod?.displayLabel || '—'}</strong>
                  </div>
                  <div className="kv-row">
                    <span className="muted">Amount</span>
                    <strong>
                      {completedIntent.currency} {(completedIntent.amountMinor / 100).toFixed(2)}
                    </strong>
                  </div>
                </div>
              )}

              {receipt && <ZraReceiptCard receipt={receipt} />}

              <button
                type="button"
                className="btn btn-primary"
                style={{ width: '100%', marginTop: 16 }}
                onClick={resetAll}
              >
                New Payment
              </button>
            </div>
          )}

          {/* PENDING 2-STEP MOMO CONFIRMATION */}
          {pendingColRef && !completedCollection && (
            <div>
              <div className="alert alert-warn">Confirm {pendingColRef.network} Payment</div>
              <div className="kv-row">
                <span className="muted">Reference</span>
                <strong className="mono">{pendingColRef.internalRef}</strong>
              </div>
              <div className="kv-row">
                <span className="muted">Phone</span>
                <strong className="mono">{pendingColRef.msisdn}</strong>
              </div>
              <div className="kv-row">
                <span className="muted">Transaction Fee</span>
                <strong>ZMW {pendingColRef.charge.toFixed(2)}</strong>
              </div>
              <div className="kv-row">
                <span className="muted">Total Debit</span>
                <strong style={{ color: 'var(--orange)' }}>ZMW {pendingColRef.total.toFixed(2)}</strong>
              </div>
              <button
                type="button"
                className="btn btn-primary"
                style={{ width: '100%', marginTop: 14 }}
                disabled={busy}
                onClick={confirmMomo}
              >
                {busy ? 'Sending PIN Prompt...' : 'Send Mobile Money PIN Prompt'}
              </button>
              <button
                type="button"
                className="btn btn-outline"
                style={{ width: '100%', marginTop: 8 }}
                onClick={resetAll}
              >
                Cancel
              </button>
            </div>
          )}

          {/* PENDING 3DS2 / BANK TRANSFER ACTION */}
          {pendingIntent?.nextAction && !completedIntent && (
            <div>
              <div className="alert alert-warn">{pendingIntent.nextAction.title}</div>
              <p className="muted" style={{ marginTop: 0 }}>
                {pendingIntent.nextAction.instructions}
              </p>
              {pendingIntent.nextAction.bankAccountNumber && (
                <div style={{ background: '#fffaf6', padding: 12, borderRadius: 10, border: '1px solid var(--border)', marginBottom: 12 }}>
                  <div className="kv-row">
                    <span className="muted">Account Name</span>
                    <strong>{pendingIntent.nextAction.bankAccountName}</strong>
                  </div>
                  <div className="kv-row">
                    <span className="muted">Account Number</span>
                    <strong className="mono">{pendingIntent.nextAction.bankAccountNumber}</strong>
                  </div>
                  <div className="kv-row">
                    <span className="muted">Reference</span>
                    <strong className="mono">{pendingIntent.nextAction.bankReference}</strong>
                  </div>
                </div>
              )}
              {(pendingIntent.nextAction.type === 'THREE_DS_CHALLENGE' ||
                pendingIntent.nextAction.type === 'MOBILE_MONEY_PROMPT') && (
                <div className="field">
                  <label>OTP / PIN Code</label>
                  <input value={otpInput} onChange={(e) => setOtpInput(e.target.value)} />
                  {pendingIntent.nextAction.sandboxHint && (
                    <div className="muted" style={{ marginTop: 5 }}>
                      {pendingIntent.nextAction.sandboxHint}
                    </div>
                  )}
                </div>
              )}
              <button
                type="button"
                className="btn btn-primary"
                style={{ width: '100%' }}
                disabled={busy}
                onClick={completeIntentAction}
              >
                {busy ? 'Verifying...' : 'Complete Verification'}
              </button>
              <button
                type="button"
                className="btn btn-outline"
                style={{ width: '100%', marginTop: 8 }}
                onClick={resetAll}
              >
                Cancel
              </button>
            </div>
          )}

          {/* MAIN CHECKOUT FORM */}
          {!pendingColRef && !pendingIntent && !completedCollection && !completedIntent && (
            <div>
              <div className="grid-2">
                <div className="field">
                  <label>Amount</label>
                  <input type="number" min="1" step="0.01" value={amount} onChange={(e) => setAmount(e.target.value)} />
                </div>
                <div className="field">
                  <label>Currency</label>
                  <select value={currency} onChange={(e) => setCurrency(e.target.value as 'ZMW' | 'USD')}>
                    <option value="ZMW">ZMW — Kwacha</option>
                    <option value="USD">USD — Dollar</option>
                  </select>
                </div>
              </div>
              <div className="grid-2">
                <div className="field">
                  <label>Customer Name</label>
                  <input value={customerName} onChange={(e) => setCustomerName(e.target.value)} />
                </div>
                <div className="field">
                  <label>Email</label>
                  <input type="email" value={customerEmail} onChange={(e) => setCustomerEmail(e.target.value)} />
                </div>
              </div>
              <div className="field">
                <label>Description</label>
                <input value={description} onChange={(e) => setDescription(e.target.value)} />
              </div>

              <div className="method-grid">
                <button
                  type="button"
                  className={`method-pill ${tab === 'momo' ? 'active' : ''}`}
                  onClick={() => setTab('momo')}
                >
                  <Smartphone size={18} />
                  Mobile Money
                </button>
                <button
                  type="button"
                  className={`method-pill ${tab === 'card' ? 'active' : ''}`}
                  onClick={() => setTab('card')}
                >
                  <CreditCard size={18} />
                  Visa / Card
                </button>
                <button
                  type="button"
                  className={`method-pill ${tab === 'prn' ? 'active' : ''}`}
                  onClick={() => setTab('prn')}
                >
                  <Landmark size={18} />
                  ZRA PRN
                </button>
                <button
                  type="button"
                  className={`method-pill ${tab === 'bank' ? 'active' : ''}`}
                  onClick={() => setTab('bank')}
                >
                  <Building2 size={18} />
                  NFS / Wallet
                </button>
              </div>

              {tab === 'momo' && (
                <div>
                  <div className="field">
                    <label>Zambian Mobile Number (+260)</label>
                    <input value={momoPhone} onChange={(e) => setMomoPhone(e.target.value)} />
                    <div style={{ marginTop: 6 }}>
                      <span className={`badge ${detectedNet ? 'badge-info' : 'badge-warn'}`}>
                        {detectedNet ? detectedNet.label : 'Use 096/076 (MTN), 097/077 (Airtel), 095/075 (Zamtel)'}
                      </span>
                    </div>
                  </div>
                  <div className="chips">
                    <button type="button" className="chip" onClick={() => setMomoPhone('260961000001')}>
                      MTN Approve
                    </button>
                    <button type="button" className="chip" onClick={() => setMomoPhone('260971000001')}>
                      Airtel Approve
                    </button>
                    <button type="button" className="chip" onClick={() => setMomoPhone('260951000001')}>
                      Zamtel Approve
                    </button>
                    <button type="button" className="chip" onClick={() => setMomoPhone('260961000002')}>
                      Insufficient Funds
                    </button>
                  </div>
                  <label style={{ display: 'flex', alignItems: 'center', gap: 7, fontSize: 13, marginBottom: 14 }}>
                    <input
                      type="checkbox"
                      checked={chargeCustomer}
                      onChange={(e) => setChargeCustomer(e.target.checked)}
                      style={{ accentColor: 'var(--orange)' }}
                    />
                    Pass gateway fee to customer
                  </label>
                  <button
                    type="button"
                    className="btn btn-primary"
                    style={{ width: '100%', padding: 13 }}
                    disabled={busy}
                    onClick={startMomo}
                  >
                    {busy ? 'Initializing...' : `Pay ${currency} ${(parseFloat(amount) || 0).toFixed(2)} with Mobile Money`}
                  </button>
                </div>
              )}

              {tab === 'card' && (
                <div>
                  <div className="field">
                    <label>Card Number</label>
                    <input value={cardNumber} onChange={(e) => setCardNumber(e.target.value)} />
                  </div>
                  <div className="grid-3">
                    <div className="field">
                      <label>Month</label>
                      <input value={expMonth} onChange={(e) => setExpMonth(e.target.value)} />
                    </div>
                    <div className="field">
                      <label>Year</label>
                      <input value={expYear} onChange={(e) => setExpYear(e.target.value)} />
                    </div>
                    <div className="field">
                      <label>CVC</label>
                      <input value={cvc} onChange={(e) => setCvc(e.target.value)} />
                    </div>
                  </div>
                  <div className="chips">
                    <button
                      type="button"
                      className="chip"
                      onClick={() => {
                        setCardNumber('4242 4242 4242 4242');
                        setCvc('424');
                      }}
                    >
                      Visa Instant
                    </button>
                    <button
                      type="button"
                      className="chip"
                      onClick={() => {
                        setCardNumber('4000 0025 0000 3155');
                        setCvc('315');
                      }}
                    >
                      Visa 3DS2 OTP
                    </button>
                    <button
                      type="button"
                      className="chip"
                      onClick={() => {
                        setCardNumber('4000 0000 0000 0002');
                        setCvc('002');
                      }}
                    >
                      Declined
                    </button>
                  </div>
                  <button
                    type="button"
                    className="btn btn-primary"
                    style={{ width: '100%', padding: 13 }}
                    disabled={busy}
                    onClick={() =>
                      runIntent({
                        type: 'CARD',
                        card: {
                          cardNumber: cardNumber.replace(/\s+/g, ''),
                          expiryMonth: parseInt(expMonth, 10) || 12,
                          expiryYear: parseInt(expYear, 10) || 2030,
                          cvc,
                          cardholderName: customerName,
                        },
                      })
                    }
                  >
                    {busy ? 'Processing Card...' : `Pay ${currency} ${(parseFloat(amount) || 0).toFixed(2)} by Card`}
                  </button>
                </div>
              )}

              {tab === 'prn' && (
                <div>
                  <div className="field">
                    <label>ZRA / Government PRN</label>
                    <div style={{ display: 'flex', gap: 8 }}>
                      <input value={prn} onChange={(e) => setPrn(e.target.value)} />
                      <button type="button" className="btn btn-outline" onClick={checkPrn} disabled={busy}>
                        Validate
                      </button>
                    </div>
                  </div>
                  {prnLookup && (
                    <div className={`alert ${prnLookup.eligible ? 'alert-ok' : 'alert-err'}`}>
                      <strong>
                        {prnLookup.prn} — {prnLookup.status}
                      </strong>
                      <div>{prnLookup.message}</div>
                    </div>
                  )}
                  <div className="field">
                    <label>Payer Mobile Number</label>
                    <input value={prnPhone} onChange={(e) => setPrnPhone(e.target.value)} />
                  </div>
                  <button
                    type="button"
                    className="btn btn-primary"
                    style={{ width: '100%', padding: 13 }}
                    disabled={busy}
                    onClick={payPrn}
                  >
                    {busy ? 'Settling PRN...' : 'Validate & Settle PRN'}
                  </button>
                </div>
              )}

              {tab === 'bank' && (
                <div>
                  <div className="field">
                    <label>Payment Rail</label>
                    <select
                      value={altRail}
                      onChange={(e) =>
                        setAltRail(e.target.value as 'BANK_TRANSFER' | 'COOPER_WALLET' | 'GOOGLE_PAY' | 'APPLE_PAY')
                      }
                    >
                      <option value="BANK_TRANSFER">Zambia NFS Instant Bank Transfer</option>
                      <option value="COOPER_WALLET">Cooper Wallet</option>
                      <option value="GOOGLE_PAY">Google Pay</option>
                      <option value="APPLE_PAY">Apple Pay</option>
                    </select>
                  </div>
                  {altRail === 'BANK_TRANSFER' ? (
                    <div className="field">
                      <label>Zambian Bank</label>
                      <select value={bankName} onChange={(e) => setBankName(e.target.value)}>
                        <option>Zanaco Bank Zambia</option>
                        <option>Stanbic Bank Zambia</option>
                        <option>Absa Bank Zambia</option>
                        <option>FNB Zambia</option>
                      </select>
                    </div>
                  ) : (
                    <div className="field">
                      <label>Wallet Handle</label>
                      <input value={walletHandle} onChange={(e) => setWalletHandle(e.target.value)} />
                    </div>
                  )}
                  <button
                    type="button"
                    className="btn btn-primary"
                    style={{ width: '100%', padding: 13 }}
                    disabled={busy}
                    onClick={() =>
                      runIntent(
                        altRail === 'BANK_TRANSFER'
                          ? {
                              type: 'BANK_TRANSFER',
                              bankTransfer: {
                                rail: 'ZAMBIA_NFS_INSTANT',
                                bankName,
                                accountHolderName: customerName,
                              },
                            }
                          : {
                              type: 'DIGITAL_WALLET',
                              wallet: { provider: altRail, walletHandle },
                            },
                      )
                    }
                  >
                    {busy ? 'Starting...' : 'Continue Payment'}
                  </button>
                </div>
              )}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
