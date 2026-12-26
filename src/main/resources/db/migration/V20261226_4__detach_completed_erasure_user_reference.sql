-- DATA-019: detach completed erasure requests from the original account identifier.
-- The request keeps its independent pseudonym_id for minimal operational evidence.
ALTER TABLE data_erasure_requests
    ALTER COLUMN user_id DROP NOT NULL;

COMMENT ON COLUMN data_erasure_requests.user_id IS
    'Null after successful erasure completion; before completion this links the request to the account being processed. pseudonym_id remains as the minimized request reference.';
