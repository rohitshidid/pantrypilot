-- Prediction settings a household chooses on the desktop Settings tab.
-- A household without a row uses the defaults in InsightsSettings.
create table insights_settings (
    household_id bigint      primary key,
    window_days  int         not null check (window_days between 3 and 60),
    lead_days    int         not null check (lead_days between 1 and 14),
    cover_days   int         not null check (cover_days between 1 and 30),
    method       varchar(20) not null,
    updated_by   bigint      not null,
    updated_at   timestamp with time zone not null
);

-- Notification kinds a member has muted in one household. Muting only hides them from that member's feed.
create table insights_muted_kind (
    household_id bigint      not null,
    user_id      bigint      not null,
    kind         varchar(30) not null,
    primary key (household_id, user_id, kind)
);
