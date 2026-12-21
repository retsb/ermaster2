/****** Object:  Schema [shop]    Script Date: 21.12.2026 14:02:11 ******/
CREATE SCHEMA [shop]
GO
/****** Object:  Table [shop].[customer]    Script Date: 21.12.2026 14:02:11 ******/
SET ANSI_NULLS ON
GO
SET QUOTED_IDENTIFIER ON
GO
CREATE TABLE [shop].[customer](
	[id] [bigint] IDENTITY(1,1) NOT NULL,
	[email] [nvarchar](200) NOT NULL,
	[created] [datetime2](7) NULL,
	[status] [varchar](10) NULL,
	[Order] [int] NULL,
	[value] [decimal](10, 2) NULL,
	[active] [bit] NOT NULL,
	[profile] [nvarchar](max) NULL,
	[uid] [uniqueidentifier] NOT NULL,
	[nick] [nvarchar](30) COLLATE Latin1_General_CS_AS NULL,
	[born] [date] NULL,
	[photo] [varbinary](max) NULL,
	[score] [float] NULL,
	[ratio] [real] NULL,
	[code] [char](1) NULL,
 CONSTRAINT [customer_pk] PRIMARY KEY CLUSTERED
(
	[id] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF) ON [PRIMARY],
 CONSTRAINT [customer_email_uq] UNIQUE NONCLUSTERED
(
	[email] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF) ON [PRIMARY]
) ON [PRIMARY] TEXTIMAGE_ON [PRIMARY]
GO
/****** Object:  Table [shop].[purchase]    Script Date: 21.12.2026 14:02:11 ******/
SET ANSI_NULLS ON
GO
SET QUOTED_IDENTIFIER ON
GO
CREATE TABLE [shop].[purchase](
	[id] [int] IDENTITY(1,1) NOT NULL,
	[customer_id] [bigint] NOT NULL,
	[amount] [decimal](10, 2) NULL,
	[note] [varchar](max) NULL,
	[tag_name] [nvarchar](40) NULL,
	[paid] [datetimeoffset](3) NULL,
	[at] [time](0) NULL,
PRIMARY KEY NONCLUSTERED
(
	[id] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF) ON [PRIMARY],
 CONSTRAINT [purchase_customer_amount] UNIQUE NONCLUSTERED
(
	[customer_id] ASC,
	[amount] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF) ON [PRIMARY]
) ON [PRIMARY] TEXTIMAGE_ON [PRIMARY]
GO
/****** Object:  Index [purchase_paid]    Script Date: 21.12.2026 14:02:11 ******/
CREATE CLUSTERED INDEX [purchase_paid] ON [shop].[purchase]
(
	[paid] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF) ON [PRIMARY]
GO
/****** Object:  Table [shop].[tag]    Script Date: 21.12.2026 14:02:11 ******/
SET ANSI_NULLS ON
GO
SET QUOTED_IDENTIFIER ON
GO
CREATE TABLE [shop].[tag](
	[name] [nvarchar](40) NOT NULL,
	[parent] [nvarchar](40) NULL,
	[it's] [int] NULL,
PRIMARY KEY CLUSTERED
(
	[name] ASC
)WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, IGNORE_DUP_KEY = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF) ON [PRIMARY]
) ON [PRIMARY]
GO
/****** Object:  View [shop].[active_customer]    Script Date: 21.12.2026 14:02:11 ******/
SET ANSI_NULLS ON
GO
SET QUOTED_IDENTIFIER ON
GO
CREATE VIEW [shop].[active_customer] AS
SELECT c.id, c.email, c.created AS since FROM shop.customer c WHERE c.status = 'active';
GO
SET ANSI_PADDING ON
GO
/****** Object:  Index [customer_nick]    Script Date: 21.12.2026 14:02:11 ******/
CREATE UNIQUE NONCLUSTERED INDEX [customer_nick] ON [shop].[customer]
(
	[nick] ASC
)
WHERE ([nick] IS NOT NULL)
WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, IGNORE_DUP_KEY = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF) ON [PRIMARY]
GO
SET ANSI_PADDING ON
GO
/****** Object:  Index [customer_status]    Script Date: 21.12.2026 14:02:11 ******/
CREATE NONCLUSTERED INDEX [customer_status] ON [shop].[customer]
(
	[status] ASC,
	[created] DESC
)
INCLUDE([born]) WITH (PAD_INDEX = OFF, STATISTICS_NORECOMPUTE = OFF, SORT_IN_TEMPDB = OFF, DROP_EXISTING = OFF, ONLINE = OFF, ALLOW_ROW_LOCKS = ON, ALLOW_PAGE_LOCKS = ON, FILLFACTOR = 90, OPTIMIZE_FOR_SEQUENTIAL_KEY = OFF) ON [PRIMARY]
GO
ALTER TABLE [shop].[customer] ADD  DEFAULT (getdate()) FOR [created]
GO
ALTER TABLE [shop].[customer] ADD  DEFAULT ('new') FOR [status]
GO
ALTER TABLE [shop].[customer] ADD  DEFAULT ((1)) FOR [active]
GO
ALTER TABLE [shop].[customer] ADD  DEFAULT (newid()) FOR [uid]
GO
ALTER TABLE [shop].[customer] ADD  DEFAULT (N'Kunde ä') FOR [nick]
GO
ALTER TABLE [shop].[customer] ADD  CONSTRAINT [DF_customer_code]  DEFAULT ('x') FOR [code]
GO
ALTER TABLE [shop].[purchase]  WITH CHECK ADD  CONSTRAINT [purchase_customer] FOREIGN KEY([customer_id])
REFERENCES [shop].[customer] ([id])
ON DELETE CASCADE
GO
ALTER TABLE [shop].[purchase] CHECK CONSTRAINT [purchase_customer]
GO
ALTER TABLE [shop].[purchase]  WITH CHECK ADD  CONSTRAINT [purchase_tag] FOREIGN KEY([tag_name])
REFERENCES [shop].[tag] ([name])
ON UPDATE CASCADE
ON DELETE SET NULL
GO
ALTER TABLE [shop].[purchase] CHECK CONSTRAINT [purchase_tag]
GO
ALTER TABLE [shop].[tag]  WITH CHECK ADD FOREIGN KEY([parent])
REFERENCES [shop].[tag] ([name])
GO
ALTER TABLE [shop].[customer]  WITH CHECK ADD  CONSTRAINT [customer_status_known] CHECK  (([status]='gone' OR [status]='active' OR [status]='new'))
GO
ALTER TABLE [shop].[customer] CHECK CONSTRAINT [customer_status_known]
GO
EXEC sys.sp_addextendedproperty @name=N'MS_Description', @value=N'login' , @level0type=N'SCHEMA',@level0name=N'shop', @level1type=N'TABLE',@level1name=N'customer', @level2type=N'COLUMN',@level2name=N'email'
GO
EXEC sys.sp_addextendedproperty @name=N'MS_Description', @value=N'Customers
of the shop – 顧客' , @level0type=N'SCHEMA',@level0name=N'shop', @level1type=N'TABLE',@level1name=N'customer'
GO
EXEC sys.sp_addextendedproperty @name=N'MS_Description', @value=N'for the status list' , @level0type=N'SCHEMA',@level0name=N'shop', @level1type=N'TABLE',@level1name=N'customer', @level2type=N'INDEX',@level2name=N'customer_status'
GO
EXEC sys.sp_addextendedproperty @name=N'MS_Description', @value=N'the customer' , @level0type=N'SCHEMA',@level0name=N'shop', @level1type=N'VIEW',@level1name=N'active_customer', @level2type=N'COLUMN',@level2name=N'id'
GO
EXEC sys.sp_addextendedproperty @name=N'MS_Description', @value=N'Who buys' , @level0type=N'SCHEMA',@level0name=N'shop', @level1type=N'VIEW',@level1name=N'active_customer'
GO
