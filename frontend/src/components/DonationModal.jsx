import React, { useState } from 'react';
import { Modal, Button, Form, InputGroup, Alert, Spinner } from 'react-bootstrap';
import { FaLock, FaCheckCircle } from 'react-icons/fa';
import paymentService from '../services/paymentService';
import { useAuth } from '../context/AuthContext';
import { useNavigate } from 'react-router-dom';

const DonationModal = ({ show, onHide, campaignTitle, campaignId }) => {
    const { user } = useAuth();
    const navigate = useNavigate();
    const [amount, setAmount] = useState(500);
    const [customAmount, setCustomAmount] = useState('');
    const [loading, setLoading] = useState(false);
    const [error, setError] = useState('');
    const [isAnonymous, setIsAnonymous] = useState(false);
    const [step, setStep] = useState(1); // 1: Amount, 2: Paying, 3: Success
    const [donation, setDonation] = useState(null);

    // Helper to select preset amounts
    const handleAmountSelect = (val) => {
        setAmount(val);
        setCustomAmount('');
    };

    // Helper for custom amount input
    const handleCustomAmountChange = (e) => {
        setCustomAmount(e.target.value);
        setAmount(Number(e.target.value));
    };

    // The server's own words when it refuses, otherwise a plain message.
    const messageFor = (err) => {
        const status = err?.response?.status;
        const detail = err?.response?.data?.detail;
        if (status === 402) return 'The payment was not completed, so nothing was charged. Please try again.';
        if (status === 401) return 'Your session has ended. Please sign in again.';
        if (detail) return detail;
        if (err?.message && !err?.response) return err.message;
        return 'Something went wrong. Please try again.';
    };

    // Creates the order, lets the donor pay on the provider's page and has the server confirm it.
    // The receipt and the beneficiary's notice are emailed by the server once the money is taken.
    const handlePayment = async () => {
        if (!user) {
            navigate('/login');
            return;
        }
        if (!amount || amount < 10) {
            setError('The smallest donation is ₹10.');
            return;
        }

        setLoading(true);
        setError('');
        setStep(2);

        try {
            const confirmed = await paymentService.donate({
                campaignId,
                amountRupees: amount,
                anonymous: isAnonymous,
                campaignTitle,
                donor: user,
            });
            setDonation(confirmed);
            setStep(3);
        } catch (err) {
            if (err?.cancelled) {
                setError('Payment cancelled. Nothing was charged.');
            } else {
                console.error('Donation failed:', err);
                setError(messageFor(err));
            }
            setStep(1);
        } finally {
            setLoading(false);
        }
    };

    // Step 1: Amount Selection
    const renderStep1 = () => (
        <>
            <Modal.Header closeButton>
                <Modal.Title>Make a Donation</Modal.Title>
            </Modal.Header>
            <Modal.Body>
                <p className="text-muted mb-3">Donating to: <strong>{campaignTitle}</strong></p>

                <Form.Label className="fw-bold">Choose Amount</Form.Label>
                <div className="d-flex gap-2 mb-3 flex-wrap">
                    {[500, 1000, 2500, 5000].map((val) => (
                        <Button
                            key={val}
                            variant={amount === val && !customAmount ? "primary" : "outline-primary"}
                            onClick={() => handleAmountSelect(val)}
                        >
                            ₹{val}
                        </Button>
                    ))}
                </div>

                <InputGroup className="mb-4">
                    <InputGroup.Text>₹</InputGroup.Text>
                    <Form.Control
                        type="number"
                        placeholder="Enter custom amount"
                        value={customAmount}
                        onChange={handleCustomAmountChange}
                    />
                </InputGroup>

                <Form.Check
                    type="checkbox"
                    label="Make this donation anonymous"
                    id="anonymous-check"
                    checked={isAnonymous}
                    onChange={(e) => setIsAnonymous(e.target.checked)}
                    className="mb-3 text-muted small"
                />

                {error && <Alert variant="danger" className="mb-3">{error}</Alert>}

                <Button
                    variant="success"
                    size="lg"
                    className="w-100"
                    onClick={handlePayment}
                    disabled={loading}
                >
                    Donate ₹{amount}
                </Button>

                <div className="text-center mt-3">
                    <small className="text-muted"><FaLock className="me-1" /> Paid securely through Razorpay. Your card details never reach MicroLift.</small>
                </div>
            </Modal.Body>
        </>
    );

    // Step 2: the donor pays in the provider's window, then the server confirms
    const renderStep2 = () => (
        <Modal.Body className="text-center py-5">
            <Spinner animation="border" variant="primary" className="mb-4" style={{ width: '3rem', height: '3rem' }} />
            <h4 className="fw-bold">Complete the payment</h4>
            <p className="text-muted">Finish paying in the Razorpay window. We confirm the donation as soon as the money is received.</p>
        </Modal.Body>
    );

    // Step 3: Success Message
    const renderStep3 = () => (
        <Modal.Body className="text-center py-5">
            <div className="mb-4 text-success"><FaCheckCircle size={60} /></div>
            <h3 className="fw-bold mb-3">Thank You!</h3>
            <p className="text-muted mb-2">Your donation of <strong>₹{donation?.amount ?? amount}</strong> was received.</p>
            <p className="text-muted small mb-4">A receipt is on its way to your email address.</p>
            <Button variant="primary" onClick={onHide}>Close</Button>
        </Modal.Body>
    );

    return (
        // enforceFocus is off so the Razorpay window, which opens on top, can take typing.
        <Modal show={show} onHide={onHide} centered enforceFocus={false} backdrop={step === 2 ? 'static' : true}>
            {step === 1 && renderStep1()}
            {step === 2 && renderStep2()}
            {step === 3 && renderStep3()}
        </Modal>
    );
};

export default DonationModal;
