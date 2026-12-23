create extension if not exists pg_cron;
select cron.schedule('daliylist-cleanup-history','0 * * * *','select daliylist.cleanup_history()');
