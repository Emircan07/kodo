CREATE TABLE public.automation_limits (
    user_id bigint NOT NULL,
    daily_loss_percent numeric(5,2),
    daily_max_entries integer,
    max_position_percent numeric(5,2),
    entries_paused boolean DEFAULT false NOT NULL,
    paused_at timestamp with time zone,
    paused_by character varying(10),
    CONSTRAINT automation_limits_daily_loss_percent_check CHECK (((daily_loss_percent > (0)::numeric) AND (daily_loss_percent <= (5)::numeric))),
    CONSTRAINT automation_limits_daily_max_entries_check CHECK (((daily_max_entries >= 1) AND (daily_max_entries <= 20))),
    CONSTRAINT automation_limits_max_position_percent_check CHECK (((max_position_percent > (0)::numeric) AND (max_position_percent <= (50)::numeric)))
);

CREATE TABLE public.bot_configurations (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    strategy_name character varying(50) DEFAULT 'RSI'::character varying NOT NULL,
    symbol character varying(20) DEFAULT 'BTCUSDT'::character varying NOT NULL,
    candle_interval character varying(10) DEFAULT '1m'::character varying NOT NULL,
    rsi_period integer DEFAULT 14 NOT NULL,
    rsi_oversold numeric(5,2) DEFAULT 30.00 NOT NULL,
    rsi_overbought numeric(5,2) DEFAULT 70.00 NOT NULL,
    risk_percent numeric(5,2) DEFAULT 1.00 NOT NULL,
    stop_loss_percent numeric(5,2) DEFAULT 2.00 NOT NULL,
    take_profit_percent numeric(5,2) DEFAULT 4.00 NOT NULL,
    enabled boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    updated_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    strategy_mode character varying(16) DEFAULT 'AUTO'::character varying NOT NULL,
    rsi_entry numeric(5,2) DEFAULT 35.00 NOT NULL,
    ema50_enabled boolean DEFAULT true NOT NULL,
    confirmation_count integer DEFAULT 2 NOT NULL,
    market character varying(20) DEFAULT 'BINANCE_SPOT'::character varying NOT NULL,
    last_processed_candle_at timestamp with time zone,
    last_rsi numeric(6,2),
    last_error text,
    last_order_submitted_at timestamp with time zone,
    oversold_detected boolean DEFAULT false NOT NULL,
    current_confirmation_count integer DEFAULT 0 NOT NULL,
    active_stop_loss_price numeric(28,12),
    active_take_profit_price numeric(28,12),
    last_candle_fetch_at timestamp with time zone,
    version bigint DEFAULT 0 NOT NULL,
    entries_blocked boolean DEFAULT false NOT NULL,
    entries_blocked_reason character varying(30),
    CONSTRAINT bot_configurations_entries_blocked_reason_check CHECK (((entries_blocked_reason)::text = ANY ((ARRAY['RESTART'::character varying])::text[]))),
    CONSTRAINT chk_bot_configuration_market CHECK (((market)::text = ANY ((ARRAY['BINANCE_SPOT'::character varying, 'US_STOCKS'::character varying])::text[]))),
    CONSTRAINT chk_confirmation_count CHECK (((confirmation_count >= 1) AND (confirmation_count <= 5))),
    CONSTRAINT chk_risk_percent CHECK (((risk_percent > (0)::numeric) AND (risk_percent <= (100)::numeric))),
    CONSTRAINT chk_rsi_entry_levels CHECK (((rsi_oversold > (0)::numeric) AND (rsi_oversold < rsi_entry) AND (rsi_entry < rsi_overbought) AND (rsi_overbought < (100)::numeric))),
    CONSTRAINT chk_rsi_levels CHECK (((rsi_oversold > (0)::numeric) AND (rsi_overbought < (100)::numeric) AND (rsi_oversold < rsi_overbought))),
    CONSTRAINT chk_rsi_period CHECK ((rsi_period > 0)),
    CONSTRAINT chk_stop_loss CHECK ((stop_loss_percent > (0)::numeric)),
    CONSTRAINT chk_strategy_mode CHECK (((strategy_mode)::text = ANY ((ARRAY['AUTO'::character varying, 'CUSTOM'::character varying])::text[]))),
    CONSTRAINT chk_take_profit CHECK ((take_profit_percent > (0)::numeric))
);

CREATE SEQUENCE public.bot_configurations_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.bot_configurations_id_seq OWNED BY public.bot_configurations.id;

CREATE TABLE public.bot_sessions (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    configuration_id bigint,
    status character varying(20) DEFAULT 'STOPPED'::character varying NOT NULL,
    started_at timestamp with time zone,
    stopped_at timestamp with time zone,
    last_heartbeat_at timestamp with time zone,
    error_message text,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    initial_capital numeric(24,12),
    CONSTRAINT chk_bot_session_status CHECK (((status)::text = ANY ((ARRAY['STOPPED'::character varying, 'STARTING'::character varying, 'RUNNING'::character varying, 'STOPPING'::character varying, 'ERROR'::character varying, 'RECOVERING'::character varying, 'INTERRUPTED'::character varying])::text[])))
);

CREATE SEQUENCE public.bot_sessions_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.bot_sessions_id_seq OWNED BY public.bot_sessions.id;

CREATE TABLE public.commission_records (
    id bigint NOT NULL,
    order_id bigint NOT NULL,
    trade_id bigint NOT NULL,
    asset character varying(20) NOT NULL,
    amount numeric(24,12) NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    accounting_processed boolean DEFAULT false NOT NULL,
    valuation_status character varying(20) DEFAULT 'PENDING'::character varying NOT NULL,
    valued_usdt_amount numeric(28,12),
    valuation_price numeric(28,12),
    valuation_symbol character varying(20),
    executed_at timestamp with time zone,
    valued_at timestamp with time zone,
    accounting_applied_at timestamp with time zone,
    CONSTRAINT chk_commission_amount_positive CHECK ((amount > (0)::numeric)),
    CONSTRAINT chk_commission_valuation_status CHECK (((valuation_status)::text = ANY ((ARRAY['PENDING'::character varying, 'VALUED'::character varying, 'UNAVAILABLE'::character varying])::text[])))
);

ALTER TABLE public.commission_records ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.commission_records_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);

CREATE TABLE public.daily_equity (
    user_id bigint NOT NULL,
    market character varying(20) NOT NULL,
    trading_day date NOT NULL,
    equity numeric(28,12) NOT NULL
);

CREATE TABLE public.orders (
    id bigint NOT NULL,
    symbol character varying(20) NOT NULL,
    order_id character varying(50),
    side character varying(10) NOT NULL,
    type character varying(20) NOT NULL,
    price numeric(18,8),
    quantity numeric(18,8) NOT NULL,
    status character varying(20) NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    user_id bigint,
    requested_quantity numeric(24,12),
    cumulative_quote_qty numeric(24,12),
    commission_amount numeric(24,12),
    commission_asset character varying(20),
    updated_at timestamp with time zone,
    client_order_id character varying(36),
    processed_executed_quantity numeric(24,12) DEFAULT 0 NOT NULL,
    processed_quote_quantity numeric(24,12) DEFAULT 0 NOT NULL,
    planned_stop_loss_price numeric(28,12),
    planned_take_profit_price numeric(28,12),
    processed_commission_amount numeric(24,12) DEFAULT 0 NOT NULL,
    processed_commission_asset character varying(20),
    commission_sync_status character varying(20) DEFAULT 'PENDING'::character varying NOT NULL,
    processed_btc_commission_amount numeric(24,12) DEFAULT 0 NOT NULL,
    position_id bigint,
    session_id bigint,
    processed_usdt_commission_amount numeric(24,12) DEFAULT 0 NOT NULL,
    processed_unsupported_commission boolean DEFAULT false NOT NULL,
    performed_by character varying(10) DEFAULT 'BOT'::character varying NOT NULL,
    market character varying(20) DEFAULT 'BINANCE_SPOT'::character varying NOT NULL,
    CONSTRAINT chk_orders_market CHECK (((market)::text = ANY ((ARRAY['BINANCE_SPOT'::character varying, 'US_STOCKS'::character varying])::text[])))
);

CREATE SEQUENCE public.orders_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.orders_id_seq OWNED BY public.orders.id;

CREATE TABLE public.positions (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    session_id bigint,
    symbol character varying(20) NOT NULL,
    side character varying(10) NOT NULL,
    status character varying(20) DEFAULT 'OPEN'::character varying NOT NULL,
    entry_price numeric(28,12) NOT NULL,
    quantity numeric(28,12) NOT NULL,
    remaining_quantity numeric(28,12),
    stop_loss_price numeric(28,12),
    take_profit_price numeric(28,12),
    opened_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    closed_at timestamp with time zone,
    source_order_db_id bigint,
    realized_quote_proceeds numeric(28,12) DEFAULT 0 NOT NULL,
    realized_cost_basis numeric(28,12) DEFAULT 0 NOT NULL,
    realized_gross_pnl numeric(28,12) DEFAULT 0 NOT NULL,
    realized_quote_commission numeric(28,12) DEFAULT 0 NOT NULL,
    realized_net_pnl numeric(28,12) DEFAULT 0 NOT NULL,
    commission_accounting_complete boolean DEFAULT true NOT NULL,
    market character varying(20) DEFAULT 'BINANCE_SPOT'::character varying NOT NULL,
    CONSTRAINT chk_position_quantity CHECK (((quantity > (0)::numeric) AND ((remaining_quantity IS NULL) OR (remaining_quantity >= (0)::numeric)))),
    CONSTRAINT chk_position_side CHECK (((side)::text = ANY ((ARRAY['BUY'::character varying, 'SELL'::character varying])::text[]))),
    CONSTRAINT chk_position_status CHECK (((status)::text = ANY ((ARRAY['OPEN'::character varying, 'CLOSED'::character varying, 'PARTIALLY_CLOSED'::character varying])::text[]))),
    CONSTRAINT chk_positions_market CHECK (((market)::text = ANY ((ARRAY['BINANCE_SPOT'::character varying, 'US_STOCKS'::character varying])::text[])))
);

CREATE SEQUENCE public.positions_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.positions_id_seq OWNED BY public.positions.id;

CREATE TABLE public.trades (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    position_id bigint,
    session_id bigint,
    symbol character varying(20) NOT NULL,
    binance_order_id character varying(100) NOT NULL,
    binance_trade_id character varying(100),
    side character varying(10) NOT NULL,
    price numeric(28,12) NOT NULL,
    quantity numeric(28,12) NOT NULL,
    quote_quantity numeric(28,12),
    commission numeric(28,12),
    commission_asset character varying(20),
    executed_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    CONSTRAINT chk_trade_side CHECK (((side)::text = ANY ((ARRAY['BUY'::character varying, 'SELL'::character varying])::text[]))),
    CONSTRAINT chk_trade_values CHECK (((price > (0)::numeric) AND (quantity > (0)::numeric)))
);

CREATE SEQUENCE public.trades_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.trades_id_seq OWNED BY public.trades.id;

CREATE TABLE public.user_watchlist_symbols (
    id bigint NOT NULL,
    user_id bigint NOT NULL,
    symbol character varying(20) NOT NULL,
    created_at timestamp with time zone DEFAULT CURRENT_TIMESTAMP NOT NULL,
    market character varying(20) DEFAULT 'BINANCE_SPOT'::character varying NOT NULL,
    asset_class character varying(20) DEFAULT 'CRYPTO'::character varying NOT NULL,
    quote_currency character varying(10) DEFAULT 'USDT'::character varying NOT NULL,
    display_name character varying(120),
    CONSTRAINT chk_watchlist_asset_class CHECK (((asset_class)::text = ANY ((ARRAY['CRYPTO'::character varying, 'EQUITY'::character varying])::text[]))),
    CONSTRAINT chk_watchlist_market CHECK (((market)::text = ANY ((ARRAY['BINANCE_SPOT'::character varying, 'US_STOCKS'::character varying, 'BIST'::character varying])::text[]))),
    CONSTRAINT chk_watchlist_symbol CHECK ((((symbol)::text = upper((symbol)::text)) AND ((length((symbol)::text) >= 1) AND (length((symbol)::text) <= 20))))
);

CREATE SEQUENCE public.user_watchlist_symbols_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.user_watchlist_symbols_id_seq OWNED BY public.user_watchlist_symbols.id;

CREATE TABLE public.users (
    id bigint NOT NULL,
    username character varying(50) NOT NULL,
    created_at timestamp without time zone DEFAULT CURRENT_TIMESTAMP,
    binance_api_key character varying(512),
    binance_api_secret character varying(512),
    binance_environment character varying(10) DEFAULT 'TESTNET'::character varying NOT NULL,
    alpaca_paper_api_key character varying(512),
    alpaca_paper_api_secret character varying(512)
);

CREATE SEQUENCE public.users_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;

ALTER SEQUENCE public.users_id_seq OWNED BY public.users.id;

ALTER TABLE ONLY public.bot_configurations ALTER COLUMN id SET DEFAULT nextval('public.bot_configurations_id_seq'::regclass);

ALTER TABLE ONLY public.bot_sessions ALTER COLUMN id SET DEFAULT nextval('public.bot_sessions_id_seq'::regclass);

ALTER TABLE ONLY public.orders ALTER COLUMN id SET DEFAULT nextval('public.orders_id_seq'::regclass);

ALTER TABLE ONLY public.positions ALTER COLUMN id SET DEFAULT nextval('public.positions_id_seq'::regclass);

ALTER TABLE ONLY public.trades ALTER COLUMN id SET DEFAULT nextval('public.trades_id_seq'::regclass);

ALTER TABLE ONLY public.user_watchlist_symbols ALTER COLUMN id SET DEFAULT nextval('public.user_watchlist_symbols_id_seq'::regclass);

ALTER TABLE ONLY public.users ALTER COLUMN id SET DEFAULT nextval('public.users_id_seq'::regclass);

ALTER TABLE ONLY public.automation_limits
    ADD CONSTRAINT automation_limits_pkey PRIMARY KEY (user_id);

ALTER TABLE ONLY public.bot_configurations
    ADD CONSTRAINT bot_configurations_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.bot_sessions
    ADD CONSTRAINT bot_sessions_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.commission_records
    ADD CONSTRAINT commission_records_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.daily_equity
    ADD CONSTRAINT daily_equity_pkey PRIMARY KEY (user_id, market, trading_day);

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT orders_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.positions
    ADD CONSTRAINT positions_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.trades
    ADD CONSTRAINT trades_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.commission_records
    ADD CONSTRAINT uk_commission_order_trade_asset UNIQUE (order_id, trade_id, asset);

ALTER TABLE ONLY public.user_watchlist_symbols
    ADD CONSTRAINT uk_user_watchlist_market_symbol UNIQUE (user_id, market, symbol);

ALTER TABLE ONLY public.user_watchlist_symbols
    ADD CONSTRAINT user_watchlist_symbols_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_pkey PRIMARY KEY (id);

ALTER TABLE ONLY public.users
    ADD CONSTRAINT users_username_key UNIQUE (username);

CREATE INDEX idx_bot_sessions_created ON public.bot_sessions USING btree (user_id, created_at DESC);

CREATE INDEX idx_bot_sessions_status ON public.bot_sessions USING btree (status);

CREATE INDEX idx_bot_sessions_user ON public.bot_sessions USING btree (user_id);

CREATE INDEX idx_bot_sessions_user_created ON public.bot_sessions USING btree (user_id, created_at DESC);

CREATE INDEX idx_commission_records_asset ON public.commission_records USING btree (asset);

CREATE INDEX idx_commission_records_order ON public.commission_records USING btree (order_id);

CREATE INDEX idx_commission_records_unprocessed ON public.commission_records USING btree (order_id, accounting_processed);

CREATE INDEX idx_commission_records_valuation_pending ON public.commission_records USING btree (valuation_status, created_at) WHERE (accounting_processed = false);

CREATE INDEX idx_orders_commission_sync ON public.orders USING btree (user_id, commission_sync_status, created_at);

CREATE INDEX idx_orders_position_id ON public.orders USING btree (position_id);

CREATE INDEX idx_orders_session_id ON public.orders USING btree (session_id);

CREATE INDEX idx_orders_status ON public.orders USING btree (status);

CREATE INDEX idx_orders_symbol ON public.orders USING btree (symbol);

CREATE INDEX idx_orders_user_created ON public.orders USING btree (user_id, created_at DESC);

CREATE INDEX idx_orders_user_id ON public.orders USING btree (user_id);

CREATE INDEX idx_orders_user_status_created ON public.orders USING btree (user_id, status, created_at);

CREATE INDEX idx_positions_symbol ON public.positions USING btree (symbol);

CREATE INDEX idx_positions_user ON public.positions USING btree (user_id);

CREATE INDEX idx_positions_user_status ON public.positions USING btree (user_id, status);

CREATE INDEX idx_trades_position ON public.trades USING btree (position_id);

CREATE INDEX idx_trades_user ON public.trades USING btree (user_id);

CREATE INDEX idx_trades_user_executed ON public.trades USING btree (user_id, executed_at DESC);

CREATE INDEX ix_bot_configurations_enabled ON public.bot_configurations USING btree (enabled, market, symbol);

CREATE INDEX ix_user_watchlist_market ON public.user_watchlist_symbols USING btree (user_id, market, created_at);

CREATE INDEX ix_user_watchlist_symbols_user_id ON public.user_watchlist_symbols USING btree (user_id, created_at);

CREATE UNIQUE INDEX uk_bot_config_user_market_symbol ON public.bot_configurations USING btree (user_id, market, symbol);

CREATE UNIQUE INDEX uk_orders_user_client_order ON public.orders USING btree (user_id, client_order_id);

CREATE UNIQUE INDEX uk_positions_user_open_symbol ON public.positions USING btree (user_id, symbol) WHERE ((status)::text = ANY ((ARRAY['OPEN'::character varying, 'PARTIALLY_CLOSED'::character varying])::text[]));

CREATE UNIQUE INDEX uk_trade_user_symbol_binance_id ON public.trades USING btree (user_id, symbol, binance_trade_id) WHERE (binance_trade_id IS NOT NULL);

CREATE UNIQUE INDEX uq_orders_one_unresolved_per_user_symbol ON public.orders USING btree (user_id, symbol) WHERE (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'NEW'::character varying, 'PARTIALLY_FILLED'::character varying])::text[])) AND (((market)::text = 'BINANCE_SPOT'::text) OR ((performed_by)::text = 'BOT'::text)));

CREATE UNIQUE INDEX uq_positions_one_active_per_user_symbol ON public.positions USING btree (user_id, symbol) WHERE ((status)::text = ANY ((ARRAY['OPEN'::character varying, 'PARTIALLY_CLOSED'::character varying])::text[]));

CREATE UNIQUE INDEX uq_positions_source_order_db_id ON public.positions USING btree (source_order_db_id);

ALTER TABLE ONLY public.automation_limits
    ADD CONSTRAINT automation_limits_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.daily_equity
    ADD CONSTRAINT daily_equity_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.bot_configurations
    ADD CONSTRAINT fk_bot_config_user FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.bot_sessions
    ADD CONSTRAINT fk_bot_session_config FOREIGN KEY (configuration_id) REFERENCES public.bot_configurations(id) ON DELETE SET NULL;

ALTER TABLE ONLY public.bot_sessions
    ADD CONSTRAINT fk_bot_session_user FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.commission_records
    ADD CONSTRAINT fk_commission_records_order FOREIGN KEY (order_id) REFERENCES public.orders(id) ON DELETE CASCADE;

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT fk_orders_position FOREIGN KEY (position_id) REFERENCES public.positions(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT fk_orders_session FOREIGN KEY (session_id) REFERENCES public.bot_sessions(id);

ALTER TABLE ONLY public.orders
    ADD CONSTRAINT fk_orders_user FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.positions
    ADD CONSTRAINT fk_position_session FOREIGN KEY (session_id) REFERENCES public.bot_sessions(id) ON DELETE SET NULL;

ALTER TABLE ONLY public.positions
    ADD CONSTRAINT fk_position_user FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.trades
    ADD CONSTRAINT fk_trade_position FOREIGN KEY (position_id) REFERENCES public.positions(id) ON DELETE SET NULL;

ALTER TABLE ONLY public.trades
    ADD CONSTRAINT fk_trade_session FOREIGN KEY (session_id) REFERENCES public.bot_sessions(id) ON DELETE SET NULL;

ALTER TABLE ONLY public.trades
    ADD CONSTRAINT fk_trade_user FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE RESTRICT;

ALTER TABLE ONLY public.user_watchlist_symbols
    ADD CONSTRAINT user_watchlist_symbols_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE;

-- The app has no sign-in: everything belongs to this one local user.
INSERT INTO public.users (username) VALUES ('local');
