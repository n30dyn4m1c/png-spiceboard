# Tok Pisin review sheet

**Status: first draft, NOT reviewed.** These Tok Pisin strings were written by a non-native writer
to get the switch working. Before the pilot, a native speaker from East or West Sepik, ideally an
extension officer, should check every line for meaning, tone and the words officers really use
(for example *kiaim* for curing, *rop* for vine, *grade* versus *mak*).

How to apply corrections: edit `app/src/main/res/values-b+tpi/strings.xml` and keep the `name`
attributes the same. Placeholders such as `%1$d` and `%1$s` must stay in each string.

Words that especially need checking: *kiaim* (curing), *polinesen* (pollination), *das (mould)*,
*Rausim* (reject grade), *bosman* (supervisor), the consent script (`farmer_consent_script`) and
all validation messages (`err_*`).

| Key | English | Tok Pisin draft | Reviewer's version |
|---|---|---|---|
| `app_name` | Spice Board Field | Spice Board Field | |
| `action_back` | Back | Go bek | |
| `action_cancel` | Cancel | Lusim | |
| `action_choose` | Choose… | Makim… | |
| `action_edit` | Edit | Senisim | |
| `action_more` | More | Moa | |
| `action_ok` | OK | Orait | |
| `action_save` | Save | Seivim | |
| `action_save_anyway` | Save anyway | Seivim tasol | |
| `saving` | Saving… | Seivim nau… | |
| `saved_on_phone` | Saved on this phone | I stap pinis long dispela fon | |
| `notes` | Notes | Ol notis | |
| `date` | Date | De | |
| `farmer` | Farmer | Fama | |
| `plot` | Plot | Gaden | |
| `photos` | Photos | Ol foto | |
| `commodity` | Crop | Kain kaikai | |
| `product_form` | Product state | Kain samting | |
| `quantity_kg` | Quantity (kg) | Hamas kilo (kg) | |
| `gps_location` | GPS location | Ples long GPS | |
| `age_15_24` | 15–24 | 15–24 | |
| `age_25_34` | 25–34 | 25–34 | |
| `age_35_44` | 35–44 | 35–44 | |
| `age_45_54` | 45–54 | 45–54 | |
| `age_55_64` | 55–64 | 55–64 | |
| `age_65_plus` | 65+ | 65 i go antap | |
| `gender_female` | Female | Meri | |
| `gender_male` | Male | Man | |
| `gender_not_stated` | Not stated | I no tok | |
| `role_extension_officer` | Extension officer | Extension opisa | |
| `role_quality_inspector` | Quality inspector | Inspekta bilong kwaliti | |
| `role_supervisor` | Supervisor | Bosman | |
| `commodity_vanilla` | Vanilla | Vanila | |
| `commodity_cardamom` | Cardamom | Kadamom | |
| `commodity_nutmeg` | Nutmeg | Natmek | |
| `commodity_cinnamon` | Cinnamon | Sinamon | |
| `commodity_pepper` | Pepper | Pepa | |
| `commodity_chilli` | Chilli | Lombo | |
| `commodity_turmeric` | Turmeric | Kawawar yelo (turmeric) | |
| `commodity_ginger` | Ginger | Kawawar | |
| `commodity_other` | Other | Narapela | |
| `form_green` | Green | Grin | |
| `form_cured` | Cured | Kiaim pinis | |
| `form_dried` | Dried | Drai pinis | |
| `form_other` | Other | Narapela | |
| `seller_farmer` | Registered farmer | Fama i gat nem pinis | |
| `seller_group` | Group / cooperative | Grup / kopretiv | |
| `seller_other` | Other seller | Narapela man i salim | |
| `grade_a` | A | A | |
| `grade_b` | B | B | |
| `grade_c` | C | C | |
| `grade_d` | D | D | |
| `grade_reject` | Reject | Rausim | |
| `colour_dark` | Dark brown / black | Braun tumas / blak | |
| `colour_brown` | Brown | Braun | |
| `colour_reddish` | Reddish brown | Braun i gat liklik ret | |
| `colour_light_patchy` | Light or patchy | Lait o i gat ol spot | |
| `colour_green` | Green / not cured | Grin / i no kiaim yet | |
| `visit_type_farm` | Farm visit | Visit long gaden | |
| `visit_type_training` | Group training | Trening long grup | |
| `topic_nursery_planting` | Nursery & planting | Nesari na planim | |
| `topic_shade_support` | Shade & support trees | Sed na diwai bilong sapotim | |
| `topic_pruning_looping` | Pruning & looping | Katim na lupim rop | |
| `topic_pollination` | Pollination | Polinesen (maritim plaua) | |
| `topic_pest_disease` | Pests & disease | Binatang na sik | |
| `topic_harvest_maturity` | Harvest timing | Taim bilong kisim prut | |
| `topic_curing` | Curing | Kiaim | |
| `topic_storage_packing` | Storage & packing | Putim gut na pekim | |
| `topic_marketing_prices` | Marketing & prices | Maket na prais | |
| `topic_record_keeping` | Record keeping | Raitim ol rekot | |
| `topic_other` | Other | Narapela | |
| `err_required` | Required | Yu mas pulimapim | |
| `err_not_a_number` | Enter a number | Raitim namba | |
| `err_out_of_range` | This number looks wrong. Please check it. | Dispela namba i luk rong. Sekim gen. | |
| `err_not_whole_number` | Enter a whole number | Raitim namba olgeta (i no gat poin) | |
| `err_invalid_phone` | Enter a PNG phone number, e.g. 7123 4567 | Raitim namba fon bilong PNG, olsem 7123 4567 | |
| `err_year_out_of_range` | Check the year | Sekim yia | |
| `err_consent_required` | The farmer must agree before you save | Fama i mas orait pastaim long yu seivim | |
| `err_gps_required` | Take a GPS point, or tick “no GPS fix” | Kisim GPS, o makim “GPS i no wok” | |
| `err_select_one` | Choose one | Makim wanpela | |
| `err_pin_too_short` | PIN must be 4 to 8 digits | PIN i mas gat 4 i go 8 namba | |
| `err_pin_mismatch` | The two PINs are different | Tupela PIN i no wankain | |
| `err_pin_wrong` | Wrong PIN | PIN i rong | |
| `err_too_few_points` | Add at least 3 corners, or clear the boundary | Putim 3 kona o moa, o klinim mak bilong arere | |
| `err_female_more_than_total` | Cannot be more than the total | I no ken winim namba olgeta | |
| `err_override_reason_required` | Explain why the grade differs from the suggestion | Tokaut as bilong grade i no wankain long tingting bilong ap | |
| `err_date_in_future` | Date cannot be in the future | De i no ken stap long bihain taim | |
| `login_title` | Who is using this phone? | Husat i yusim dispela fon? | |
| `login_who` | Officer | Opisa | |
| `login_pin` | PIN | PIN | |
| `login_button` | Log in | Go insait | |
| `login_locked` | Too many tries. Wait %1$d seconds. | Yu traim planti taim tumas. Wet %1$d sekon. | |
| `login_forgot_hint` | Forgot your PIN? Ask your supervisor to add you again. Records are not lost. | Yu lusim tingting long PIN? Askim bosman long putim yu gen. Ol rekot i no lus. | |
| `setup_title_first` | Set up this phone | Redim dispela fon | |
| `setup_title_add` | Add officer | Putim nupela opisa | |
| `setup_intro` | Enter the officer who will use this phone. Everything is saved on the phone and works without signal. | Raitim nem bilong opisa i yusim dispela fon. Olgeta samting i stap long fon na i wok taim signal i no gat. | |
| `setup_name` | Full name | Nem olgeta | |
| `setup_role` | Role | Wok | |
| `setup_pin` | Choose a PIN (4–8 digits) | Makim PIN (4–8 namba) | |
| `setup_pin_again` | Type the PIN again | Raitim PIN gen | |
| `menu_add_officer` | Add officer | Putim nupela opisa | |
| `menu_logout` | Log out | Go ausait | |
| `home_hello` | %1$s · %2$s | %1$s · %2$s | |
| `home_register_farmer` | Register farmer | Raitim nupela fama | |
| `home_farmers` | Farmers | Ol fama | |
| `home_visit` | Extension visit | Visit / trening | |
| `home_harvest` | Harvest | Kisim prut | |
| `home_purchase` | Purchase | Baim | |
| `home_inspection` | Quality check | Sekim kwaliti | |
| `home_records` | Recent records | Ol nupela rekot | |
| `sync_all_done` | All records uploaded | Olgeta rekot i go pinis | |
| `sync_pending` | %1$d records waiting to upload | %1$d rekot i wet long go | |
| `sync_safe_on_phone` | Records are safe on this phone until they upload. | Ol rekot i stap gut long fon inap long ol i go. | |
| `sync_never` | Not uploaded yet | I no go yet | |
| `sync_not_configured` | Not connected to a server yet | I no konek long seva yet | |
| `sync_nothing` | Nothing to upload | Nogat samting long salim | |
| `sync_success` | Upload worked | Salim i orait | |
| `sync_failed` | Upload failed; will retry | Salim i no wok; bai traim gen | |
| `sync_last_attempt` | Last try %1$s: %2$s | Las traim %1$s: %2$s | |
| `sync_now` | Upload now | Salim nau | |
| `sync_badge_pending` | Not sent | I no go yet | |
| `sync_badge_synced` | Sent | I go pinis | |
| `sync_badge_conflict` | Check | Sekim | |
| `farmer_new_title` | Register farmer | Raitim nupela fama | |
| `farmer_edit_title` | Edit farmer | Senisim fama | |
| `farmer_section_person` | Person | Man o meri | |
| `farmer_section_location` | Where they live | Ples em i stap | |
| `farmer_section_consent` | Consent | Orait bilong fama | |
| `farmer_name` | Full name | Nem olgeta | |
| `farmer_gender` | Gender | Man o meri | |
| `farmer_birth_year` | Year of birth (if known) | Yia em i kamap (sapos yu save) | |
| `farmer_age_band` | Age group | Krismas (grup) | |
| `farmer_phone` | Phone number | Namba fon | |
| `farmer_photo` | Photo of farmer | Foto bilong fama | |
| `farmer_province` | Province | Provins | |
| `farmer_district` | District | Distrik | |
| `farmer_llg` | LLG | LLG | |
| `farmer_village` | Village / ward | Ples / wod | |
| `farmer_group` | Farmer group (if any) | Grup bilong fama (sapos i gat) | |
| `farmer_group_value` | Group: %1$s | Grup: %1$s | |
| `farmer_consent_script` | Read to the farmer: “The Spice Board will keep your name, location and farm details to plan support and record sales. We will not sell your information. You can ask us to remove it.” | Ritim long fama: “Spice Board bai holim nem, ples na ol samting bilong gaden bilong yu long plenim halivim na raitim ol salim. Mipela i no ken salim ol infomesen bilong yu. Yu ken askim mipela long rausim.” | |
| `farmer_consent_given` | The farmer agrees | Fama i orait | |
| `farmer_duplicate_warning` | A farmer with this name is already registered in this village. Check it is not the same person, then tap “Save anyway”. | Wanpela fama i gat dispela nem i stap pinis long dispela ples. Sekim olsem em i no wankain man o meri, na presim “Seivim tasol”. | |
| `farmer_pick` | Choose farmer | Makim fama | |
| `farmer_search_hint` | Search name, village or phone | Painim nem, ples o namba fon | |
| `farmer_none_found` | No farmers found | I no gat fama | |
| `plot_add` | Add plot (GPS) | Putim gaden (GPS) | |
| `plot_pin` | Plot location (stand in the plot) | Ples bilong gaden (sanap insait long gaden) | |
| `plot_no_gps_fix` | No GPS fix possible here; record later | GPS i no wok hia; bai kisim bihain | |
| `plot_name` | Plot name | Nem bilong gaden | |
| `plot_variety` | Variety | Kain | |
| `plot_variety_quick` | Common vanilla varieties | Ol kain vanila | |
| `plot_vines` | Number of vines | Hamas rop (vine) | |
| `plot_planting_year` | Year planted | Yia em i planim | |
| `plot_area` | Area (hectares) | Bikpela bilong gaden (hekta) | |
| `plot_area_from_boundary` | Area measured from walked boundary | Bikpela i kam long wokabaut raun long arere | |
| `plot_has_gps` | GPS saved | GPS i stap | |
| `plot_no_gps` | No GPS yet | I no gat GPS yet | |
| `plot_vines_value` | %1$d vines | %1$d rop | |
| `plot_planted_value` | planted %1$d | planim %1$d | |
| `plots_title` | Plots (%1$d) | Ol gaden (%1$d) | |
| `plots_none` | No plots yet. Add one while standing in the plot. | I no gat gaden yet. Putim wanpela taim yu sanap insait long gaden. | |
| `visits_title` | Recent visits | Ol nupela visit | |
| `visits_none` | No visits yet | I no gat visit yet | |
| `boundary_title` | Walk the boundary (optional) | Wokabaut raun long arere (sapos yu laik) | |
| `boundary_hint` | Walk round the plot edge and tap “Add corner” at each corner. | Wokabaut raun long arere bilong gaden na presim “Putim kona” long olgeta kona. | |
| `boundary_points` | Corners: %1$d | Ol kona: %1$d | |
| `boundary_area` | Area: %1$s | Bikpela: %1$s | |
| `boundary_start` | Start walking | Statim wokabaut | |
| `boundary_add_corner` | Add corner here | Putim kona hia | |
| `boundary_undo` | Undo last | Rausim las | |
| `boundary_clear` | Clear | Klinim | |
| `boundary_use_area` | Use this area | Yusim dispela | |
| `gps_permission_needed` | The app needs precise location to record GPS points. | Ap i mas kisim stret ples (location) long raitim GPS. | |
| `gps_allow` | Allow location | Orait long location | |
| `gps_turn_on_hint` | Location is switched off on this phone. | Location i op long dispela fon. | |
| `gps_open_settings` | Turn on location | Onim location | |
| `gps_start` | Get GPS | Kisim GPS | |
| `gps_searching` | Looking for satellites… stand in the open if you can. This can take a few minutes. | Painim ol satelait… sanap long ples klia sapos inap. Em inap kisim sampela minit. | |
| `gps_accuracy` | Accuracy ±%1$d m (%2$s) | Stret ±%1$d m (%2$s) | |
| `gps_quality_good` | good | gutpela | |
| `gps_quality_fair` | fair | orait liklik | |
| `gps_quality_poor` | poor, wait a little | nogut, wet liklik | |
| `gps_outside_png` | This point is outside PNG. Wait for a better fix. | Dispela ples i stap ausait long PNG. Wet long gutpela GPS. | |
| `gps_use_this` | Use this location | Yusim dispela ples | |
| `gps_saved` | Saved: %1$s, %2$s (±%3$d m) | I stap: %1$s, %2$s (±%3$d m) | |
| `gps_retake` | Take again | Kisim gen | |
| `photo_take` | Take photo | Kisim foto | |
| `photo_processing` | Saving photo… | Seivim foto… | |
| `photo_remove` | Remove photo | Rausim foto | |
| `photo_failed` | Photo could not be saved. Try again. | Foto i no seiv. Traim gen. | |
| `photo_no_camera` | No camera app found on this phone | I no gat kamera ap long dispela fon | |
| `visit_title` | Extension visit | Visit / trening | |
| `visit_type` | Type | Kain | |
| `visit_host_farmer` | Host farmer (optional) | Fama i holim (sapos i gat) | |
| `visit_group_name` | Group or place name | Nem bilong grup o ples | |
| `visit_attendees_total` | People attending | Hamas manmeri i kam | |
| `visit_attendees_female` | Of them, women | Hamas meri long ol | |
| `visit_topics` | Topics covered | Ol toktok yu givim | |
| `visit_advice` | Advice given | Tok save yu givim | |
| `visit_pests` | Pests or disease seen | Binatang o sik yu lukim | |
| `harvest_title` | Record harvest | Raitim prut | |
| `purchase_title` | Record purchase | Raitim baim | |
| `purchase_section_who` | Who | Husat | |
| `purchase_section_what` | What | Wanem samting | |
| `purchase_section_where` | Where | We | |
| `purchase_seller_type` | Seller | Man i salim | |
| `purchase_seller` | Farmer selling | Fama i salim | |
| `purchase_seller_name` | Seller name | Nem bilong man i salim | |
| `purchase_buyer` | Buyer / company | Baia / kampani | |
| `purchase_buyer_licence` | Buyer licence no. (if known) | Namba laisens bilong baia (sapos yu save) | |
| `purchase_grade` | Grade (if graded) | Grade (sapos i gat) | |
| `purchase_price_per_kg` | Price per kg (Kina) | Prais long wanpela kilo (Kina) | |
| `purchase_total` | Total: %1$s | Olgeta: %1$s | |
| `purchase_location_name` | Place of sale | Ples bilong salim | |
| `purchase_receipt_photo` | Receipt photo | Foto bilong risit | |
| `inspection_title` | Quality check | Sekim kwaliti | |
| `inspection_lot_code` | Lot code | Namba bilong lot | |
| `inspection_lot_code_hint` | Write this code on the bag or label. | Raitim dispela namba long bek o lebel. | |
| `inspection_farmer_optional` | Farmer (optional) | Fama (sapos i gat) | |
| `inspection_seller_name` | Seller / owner name | Nem bilong papa bilong lot | |
| `inspection_section_measure` | Measurements | Ol mak | |
| `inspection_weight` | Lot weight | Hevi bilong lot | |
| `inspection_length` | Average bean length | Longpela bilong bin (namel) | |
| `inspection_moisture` | Moisture | Wara insait (moisture) | |
| `inspection_colour` | Colour | Kala | |
| `inspection_splits` | Split beans | Ol bin i bruk | |
| `inspection_mould` | Mould present | I gat das (mould) | |
| `inspection_section_grade` | Grade | Grade | |
| `inspection_suggested` | Suggested grade: %1$s | Grade ap i tingim: %1$s | |
| `inspection_suggested_hint` | A guide only. You decide the final grade. Thresholds are provisional until the Board confirms its standard. | Em gaid tasol. Yu yet makim las grade. Ol mak i no pinis yet inap Bod i strongim standet. | |
| `inspection_final_grade` | Final grade | Las grade | |
| `records_none` | Nothing recorded yet | I no gat rekot yet | |
| `menu_server` | Server connection | Konek long seva | |
| `sync_not_enrolled` | This phone may not upload any more. Ask for a new connection code. | Dispela fon i no inap salim moa. Askim nupela kod bilong konek. | |
| `sync_conflicts` | %1$d records need checking by a supervisor | %1$d rekot i mas kisim sekim long bosman | |
| `sync_connect` | Connect to server | Konekim long seva | |
| `server_title` | Server connection | Konek long seva | |
| `server_intro` | Ask your supervisor for the server address and a one-time connection code from the Board dashboard. You only do this once per phone. | Askim bosman long adres bilong seva na wanpela kod bilong konek long dasbod bilong Bod. Yu mekim dispela wanpela taim tasol long wanpela fon. | |
| `server_url` | Server address | Adres bilong seva | |
| `server_code` | Connection code | Kod bilong konek | |
| `server_phone_name` | Name for this phone (optional) | Nem bilong dispela fon (sapos yu laik) | |
| `server_connect` | Connect | Konekim | |
| `server_busy` | Connecting… | I wok long konek… | |
| `server_connected` | Connected to %1$s as "%2$s" | I konek pinis long %1$s olsem "%2$s" | |
| `server_disconnect` | Disconnect this phone | Rausim konek bilong dispela fon | |
| `server_disconnect_confirm` | Stop uploading from this phone? Records stay on the phone. To connect again you will need a new code. | Stopim salim long dispela fon? Ol rekot i stap yet long fon. Bilong konek gen, yu mas kisim nupela kod. | |
| `server_reconnect_hint` | To move this phone to another server, enter the new address and a new code below. | Bilong senisim seva, raitim nupela adres na nupela kod long hia. | |
| `server_err_url` | Enter an address that starts with https:// | Raitim adres i stat long https:// | |
| `server_err_code` | The code is wrong, already used or too old. Ask for a new one. | Kod i no stret, o i yusim pinis, o em i lapun tumas. Askim nupela kod. | |
| `server_err_network` | Could not reach the server. Check the address and your signal. | I no inap painim seva. Sekim adres na signal. | |
| `server_err_server` | The server had a problem (%1$d). Try again later. | Seva i gat hevi (%1$d). Traim gen bihain. | |
